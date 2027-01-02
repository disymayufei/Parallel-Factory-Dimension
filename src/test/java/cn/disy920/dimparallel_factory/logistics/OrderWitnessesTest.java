package cn.disy920.dimparallel_factory.logistics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OrderWitnessesTest {
    private final ListTag blocks = new ListTag();
    private final List<CompoundTag> receipts = new ArrayList<>();
    private final CompoundTag chunk = new CompoundTag();
    private final UUID marker = UUID.randomUUID();

    private void add(BlockPos pos) {
        var block = new CompoundTag();
        block.putString("id", "create:packager");
        block.putInt("x", pos.getX());
        block.putInt("y", pos.getY());
        block.putInt("z", pos.getZ());
        var data = new CompoundTag();
        data.putUUID(OrderWitnesses.MARKER, marker);
        block.put("NeoForgeData", data);
        blocks.add(block);
        chunk.put("block_entities", blocks);
        var receipt = new CompoundTag();
        receipt.putLong("pos", pos.asLong());
        receipt.putUUID("marker", marker);
        receipts.add(receipt);
    }

    @Test void largeControllerRequiresEveryBoxExactlyOnceIncludingAfterRestart() {
        for (int i = 0; i < 1024; ++i) { add(new BlockPos(-16 + (i & 15), 65 + (i >> 8), i >> 4 & 15)); }
        Collections.reverse(receipts);
        assertTrue(OrderWitnesses.verify(chunk, receipts, true));
        assertTrue(OrderWitnesses.verify(chunk, receipts, false));
        var last = blocks.removeLast();
        assertFalse(OrderWitnesses.verify(chunk, receipts, true));
        blocks.add(last);
        blocks.add(last.copy());
        assertFalse(OrderWitnesses.verify(chunk, receipts, true));
        blocks.removeLast();
        blocks.getCompound(333).getCompound("NeoForgeData").putUUID(OrderWitnesses.MARKER, UUID.randomUUID());
        assertFalse(OrderWitnesses.verify(chunk, receipts, false));
    }

    @Test void malformedOrAmbiguousEvidenceNeverSucceeds() {
        assertFalse(OrderWitnesses.verify(chunk, receipts, true));
        add(BlockPos.ZERO);
        var receipt = receipts.getFirst();
        assertFalse(OrderWitnesses.verify(chunk, List.of(receipt, receipt.copy()), false));
        receipt.remove("pos");
        assertFalse(OrderWitnesses.verify(chunk, receipts, false));
        receipt.putLong("pos", 0);
        blocks.getCompound(0).remove("z");
        assertFalse(OrderWitnesses.verify(chunk, receipts, false));
    }

    @Test void legacySnapshotsMatchExactNbtOrMarkedRecoveryPackagerOutput() {
        add(new BlockPos(-14, 64, 5));
        var receipt = receipts.getFirst();
        var block = blocks.getCompound(0);
        receipt.remove("marker");
        receipt.put("expected", block.copy());
        block.putBoolean("keepPacked", true);
        assertTrue(OrderWitnesses.verify(chunk, receipts, false));
        assertTrue(block.getBoolean("keepPacked"));
        block.putInt("AnimationTicks", 1);
        assertFalse(OrderWitnesses.verify(chunk, receipts, false));
        assertTrue(OrderWitnesses.verify(chunk, receipts, true));
        block.put("HeldBox", new CompoundTag());
        assertFalse(OrderWitnesses.verify(chunk, receipts, true));
        block.remove("HeldBox");
        block.getCompound("NeoForgeData").remove(OrderWitnesses.MARKER);
        receipt.getCompound("expected").getCompound("NeoForgeData").remove(OrderWitnesses.MARKER);
        assertFalse(OrderWitnesses.verify(chunk, receipts, true));
    }
}
