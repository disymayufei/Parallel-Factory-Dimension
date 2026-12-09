package cn.disy920.dimparallel_factory.freight;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CreateOrderJournalTest {
    @TempDir Path dir;

    private static CompoundTag request(UUID player) {
        var data = new CompoundTag();
        data.putUUID("owner", player);
        data.putString("address", "receiver");
        return data;
    }

    @Test void competingSubmissionsAndRecoveryKeepDistinctOrders() throws Exception {
        var journal = new CreateOrderJournal(dir);
        var owner = UUID.randomUUID();
        var gate = new CountDownLatch(1);
        Set<UUID> ids = new HashSet<>();
        try (var pool = Executors.newFixedThreadPool(8)) {
            List<Future<UUID>> writes = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                writes.add(pool.submit(() -> {
                    gate.await();
                    return journal.enqueue(request(owner));
                }));
            }
            gate.countDown();
            for (var f : writes) { assertTrue(ids.add(f.get())); }
        }
        var restored = new CreateOrderJournal(dir);
        Set<UUID> pending = new HashSet<>();
        while (restored.queued() > 0) { assertTrue(pending.add(restored.poll())); }
        assertEquals(ids, pending);
        assertEquals(10, restored.recent(owner, false).size());
        assertTrue(restored.recent(UUID.randomUUID(), false).isEmpty());
    }

    @Test void incompleteWritesDoNotEraseOrReplayAnAmbiguousOrder() throws Exception {
        var journal = new CreateOrderJournal(dir);
        var id = journal.enqueue(request(UUID.randomUUID()));
        journal.transition(id, "packing", "", null);
        Files.write(dir.resolve("freight-interrupted.tmp"), new byte[]{10, 0, 0});
        for (int i = 0; i < 2; i++) {
            journal = new CreateOrderJournal(dir);
            assertEquals("review", journal.get(id).getString("state"));
            assertEquals(id, journal.recent(null, true).getFirst().getUUID("id"));
            assertEquals(0, journal.queued());
        }
    }

    @Test void failedCommitCannotPublishSuccessfulReceipt() throws Exception {
        var journal = new CreateOrderJournal(dir);
        var id = journal.enqueue(request(UUID.randomUUID()));
        journal.transition(id, "packing", "", null);
        Path moved = Files.move(dir.resolve(id + ".order"), dir.resolve("prior"));
        Files.createDirectory(dir.resolve(id + ".order"));
        assertThrows(IOException.class, () -> journal.transition(id, "packed", "1/1", new CompoundTag()));
        assertEquals("packing", journal.get(id).getString("state"));
        Files.delete(dir.resolve(id + ".order"));
        Files.move(moved, dir.resolve(id + ".order"));
        assertEquals("review", new CreateOrderJournal(dir).get(id).getString("state"));
    }

    @Test void oldReviewSurvivesWithoutLockingTheGaugeOrUnlockingANewerOrder() throws Exception {
        var request = new CompoundTag();
        request.putString("gauge", "minecraft:overworld/123/BOTTOM_RIGHT/network");
        String key = request.getString("gauge");
        var journal = new CreateOrderJournal(dir);
        UUID interrupted = journal.beginGauge(request);
        journal = new CreateOrderJournal(dir);
        assertEquals("review", journal.get(interrupted).getString("state"));
        assertFalse(journal.blockedGauge(key));
        UUID second = journal.beginGauge(request);
        journal.transition(second, "review", "ambiguous receipt", null);
        assertFalse(journal.blockedGauge(key));
        UUID active = journal.beginGauge(request);
        journal.transition(active, "checkpoint", "", null);
        var restored = new CreateOrderJournal(dir);
        restored.transition(interrupted, "closed", "checked", null);
        assertTrue(restored.blockedGauge(key));
        assertThrows(IllegalStateException.class, () -> restored.beginGauge(request));
        restored.transition(active, "packed", "", null);
        assertFalse(restored.blockedGauge(key));
        assertEquals("review", restored.get(second).getString("state"));
    }
}
