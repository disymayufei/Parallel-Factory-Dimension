package cn.disy920.dimparallel_factory.freight;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class BeltDebitsTest {
    @TempDir Path directory;
    private static final String LEVEL = "minecraft:the_nether";
    private static final BlockPos POS = new BlockPos(-501, 64, 39);
    private static final ChunkPos CHUNK = new ChunkPos(POS);
    private final UUID id = UUID.randomUUID();
    private final UUID token = UUID.randomUUID();
    private final CompoundTag stack = new CompoundTag();
    private final CompoundTag tag = new CompoundTag();

    BeltDebitsTest() {
        stack.putString("id", "minecraft:stone");
        stack.putInt("count", 4);
        tag.put("stack", stack);
        tag.putUUID("route", UUID.randomUUID());
        tag.putUUID("owner", UUID.randomUUID());
        tag.putUUID("session", UUID.randomUUID());
        tag.putLong("sequence", 1);
        BeltDebits.stamp(tag, LEVEL, POS, token);
    }

    private CompoundTag image(BlockPos pos, UUID... transports) {
        var inventory = new CompoundTag();
        var items = new ListTag();
        for (UUID transport : transports) {
            var copy = new CompoundTag();
            copy.put("Item", stack.copy());
            copy.putUUID(BeltDebits.TOKEN, transport);
            items.add(copy);
        }
        inventory.put("Items", items);
        var belt = new CompoundTag();
        belt.putInt("x", pos.getX());
        belt.putInt("y", pos.getY());
        belt.putInt("z", pos.getZ());
        belt.putString("id", "create:belt");
        belt.putBoolean("IsController", true);
        belt.put("Inventory", inventory);
        var entities = new ListTag();
        entities.add(belt);
        var result = new CompoundTag();
        result.put("block_entities", entities);
        return result;
    }

    @Test
    void staleSavedCopyIsRemovedOnceButIdenticalReplacementIsUntouched() throws Exception {
        var guards = new BeltDebits();
        guards.watch(tag);
        var other = UUID.randomUUID();
        var chunk = image(POS, token, other);
        assertFalse(guards.reconcile(LEVEL, CHUNK, image(POS.east(), token)));
        assertFalse(guards.reconcile("minecraft:overworld", CHUNK, chunk));
        assertFalse(guards.reconcile(LEVEL, new ChunkPos(POS.offset(32, 0, 0)), chunk));
        assertTrue(guards.reconcile(LEVEL, CHUNK, chunk));
        assertEquals(image(POS, other), chunk);
        assertFalse(guards.reconcile(LEVEL, CHUNK, chunk));
        assertTrue(guards.waiting(Set.of(token)));
        assertTrue(guards.reconcile(LEVEL, CHUNK, image(POS, token)));
        guards.confirm(new BeltDebits.Location(LEVEL, CHUNK),
                Map.of(token, new BeltDebits.Claim(token, POS, stack)), chunk);
        assertTrue(guards.empty());
    }

    private ListTag carriers(CompoundTag image) {
        return image.getList("block_entities", Tag.TAG_COMPOUND).getCompound(0)
                .getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
    }

    @Test
    void partialExternalTakeCannotResurrectThePreviousTwelveOrTouchANewTransport() throws Exception {
        var guards = new BeltDebits();
        stack.putInt("count", 9);
        BeltDebits.stamp(tag, LEVEL, POS, token, 12, null);
        guards.watch(tag);
        assertTrue(guards.blocked(token));
        for (int saved : List.of(12, 11, 9)) {
            var replacement = UUID.randomUUID();
            var image = image(POS, token, replacement);
            carriers(image).getCompound(0).getCompound("Item").putInt("count", saved);
            assertTrue(guards.reconcile(LEVEL, CHUNK, image));
            assertEquals(image(POS, replacement), image);
            assertFalse(guards.blocked(token));
        }
        var damaged = image(POS, token);
        carriers(damaged).getCompound(0).getCompound("Item").putInt("count", 13);
        assertThrows(IOException.class, () -> guards.reconcile(LEVEL, CHUNK, damaged));
        assertThrows(IOException.class, () -> guards.watch(tag));
    }

    @Test
    void legacyWithdrawalRequiresItsSpecificFullCarrierOrANewerPersistedIdentity() throws Exception {
        var guards = new BeltDebits();
        var image = image(POS, UUID.randomUUID(), token);
        var old = carriers(image).getCompound(1);
        old.remove(BeltDebits.TOKEN);
        old.putFloat("Pos", 7.625F);
        old.putInt("InSegment", 1);
        old.putInt("Angle", 169);
        old.getCompound("Item").putInt("count", 12);
        stack.putInt("count", 9);
        BeltDebits.stamp(tag, LEVEL, POS, token, 12, new BeltDebits.Legacy(1, old));
        guards.watch(tag);
        var newer = image.copy();
        carriers(newer).getCompound(1).putUUID(BeltDebits.TOKEN, UUID.randomUUID());
        assertFalse(guards.reconcile(LEVEL, CHUNK, newer));
        var another = image.copy();
        carriers(another).getCompound(1).putFloat("Pos", 8F);
        assertFalse(guards.reconcile(LEVEL, CHUNK, another));
        assertTrue(guards.reconcile(LEVEL, CHUNK, image));
        assertEquals(1, carriers(image).size());
        assertTrue(guards.reconcile(LEVEL, CHUNK, image(POS, token)));
        var corrupt = tag.copy();
        corrupt.getCompound(BeltDebits.SOURCE).getCompound("legacy").remove("Angle");
        assertThrows(IOException.class, () -> new BeltDebits().watch(corrupt));
    }

    @Test
    void aSecondCrashDuringLegacyMigrationKeepsOriginalIndices() throws Exception {
        var original = image(POS, token, UUID.randomUUID());
        for (var raw : carriers(original)) {
            var old = (CompoundTag)raw;
            old.remove(BeltDebits.TOKEN);
            old.putFloat("Pos", 1.5f);
            old.putInt("InSegment", 1);
            old.putInt("Angle", 75);
        }
        var guards = new BeltDebits();
        BeltDebits.stamp(tag, LEVEL, POS, token, 4, BeltDebits.legacy(0, carriers(original).getCompound(0)));
        guards.watch(tag);
        var loading = original.copy();
        assertTrue(guards.reconcile(LEVEL, CHUNK, loading));
        assertEquals(1, carriers(loading).size());
        var survivor = BeltDebits.legacy(0, carriers(loading).getCompound(0));
        assertEquals(1, survivor.slot());
        assertEquals(carriers(original).getCompound(1), survivor.carrier());
        BeltDebits.stamp(tag, LEVEL, POS, UUID.randomUUID(), 4, survivor);
        guards.watch(tag);
        assertTrue(guards.reconcile(LEVEL, CHUNK, original));
        assertTrue(carriers(original).isEmpty());
    }

    @Test
    void repeatedTransportInDifferentChunksIsRejectedBeforePublication() throws Exception {
        var guards = new BeltDebits();
        guards.publish(guards.prepare(tag));
        BeltDebits.stamp(tag, LEVEL, POS.offset(32, 0, 0), token);
        assertThrows(IOException.class, () -> guards.prepare(tag));
    }

    @Test
    void snapshotDoesNotRetireNewWithdrawalsAndConflictIsAtomic() throws Exception {
        var guards = new BeltDebits();
        guards.watch(tag);
        var key = new BeltDebits.Location(LEVEL, CHUNK);
        var paused = guards.snapshot().get(key);
        var next = UUID.randomUUID();
        BeltDebits.stamp(tag, LEVEL, POS, next);
        guards.watch(tag);
        var image = image(POS, token, next, token);
        var copy = image.copy();
        assertThrows(IOException.class, () -> guards.reconcile(LEVEL, CHUNK, image));
        assertEquals(copy, image);
        assertTrue(guards.blocked(next));
        assertTrue(guards.blocked(token));
        guards.confirm(key, paused, image(POS));
        assertTrue(guards.blocked(next));
        assertFalse(guards.blocked(token));
        assertTrue(guards.waiting(Set.of(next)));
    }

    @Test
    void unreadableInventoryNeverConfirmsAnUnloadedWithdrawal() throws Exception {
        var guards = new BeltDebits();
        guards.watch(tag);
        var key = new BeltDebits.Location(LEVEL, CHUNK);
        var snap = guards.snapshot().get(key);
        var damaged = image(POS, token);
        carriers(damaged).getCompound(0).putString(BeltDebits.TOKEN, "broken");
        assertThrows(IOException.class, () -> guards.confirm(key, snap, damaged));
        assertThrows(IOException.class, () -> guards.confirm(key, snap, new CompoundTag()));
        damaged.getList("block_entities", Tag.TAG_COMPOUND).getCompound(0).remove("Inventory");
        assertThrows(IOException.class, () -> guards.reconcile(LEVEL, CHUNK, damaged));
        assertTrue(guards.blocked(token));
        assertTrue(guards.waiting(Set.of(token)));
    }

    @Test
    void contradictoryOrMalformedTokenCannotSpendAnotherStack() throws Exception {
        var guards = new BeltDebits();
        var invalid = tag.copy();
        invalid.getCompound(BeltDebits.SOURCE).remove("controller");
        assertThrows(IOException.class, () -> guards.watch(invalid));
        guards.watch(tag);
        var chunk = image(POS, token);
        carriers(chunk).getCompound(0).getCompound("Item").putInt("count", 3);
        var before = chunk.copy();
        assertThrows(IOException.class, () -> guards.reconcile(LEVEL, CHUNK, chunk));
        assertEquals(before, chunk);
        assertTrue(guards.waiting(Set.of(token)));
    }

    @Test
    void unloadedSourceAndAbortedSaveCannotClearTheJournalOrOfferAnOrphan() throws Exception {
        var journal = new FreightJournal(directory);
        var entry = new FreightFrames.Entry(id, tag);
        try (var log = new FreightAdmissions(journal)) {
            log.admitWithdrawn(List.of(new FreightAdmissions.Withdrawal(entry, FreightFrames.encode(entry))));
            assertTrue(log.complete(id));
            log.commit(log.seal());
            assertTrue(log.changed());
            log.exportOnStop();
        }
        try (var log = new FreightAdmissions(journal)) {
            log.recover(route -> false, new HashSet<>(), ignored -> fail("claimable orphan"));
            assertFalse(Files.exists(journal.file(id, "parcel")));
            var key = new BeltDebits.Location(LEVEL, CHUNK);
            var claims = Map.of(token, new BeltDebits.Claim(token, POS, stack));
            log.debits.confirm(key, claims, image(POS, token));
            assertTrue(log.debits.waiting(Set.of(token)));
            log.debits.confirm(key, claims, image(POS));
            assertTrue(log.debits.empty());
            log.exportOnStop();
            assertTrue(Files.exists(journal.file(id, "parcel")));
        }
    }
}
