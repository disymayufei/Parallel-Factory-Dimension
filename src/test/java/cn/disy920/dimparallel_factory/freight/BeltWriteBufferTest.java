package cn.disy920.dimparallel_factory.freight;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class BeltWriteBufferTest {
    private final UUID route = UUID.randomUUID();

    private FreightAdmissions.Withdrawal row(int amount) throws IOException {
        var tag = new CompoundTag();
        tag.putUUID("owner", route);
        tag.putUUID("session", route);
        tag.putUUID("route", route);
        tag.putLong("sequence", 1);
        var stack = new CompoundTag();
        stack.putString("id", "minecraft:stone");
        stack.putInt("count", amount);
        tag.put("stack", stack);
        var entry = new FreightFrames.Entry(UUID.randomUUID(), tag);
        return new FreightAdmissions.Withdrawal(entry, FreightFrames.encode(entry));
    }

    @Test void aSlowForceDoesNotBlockTheWorldOrPublishAnythingAndCountsRealItems() throws Exception {
        var start = new CountDownLatch(1);
        var disk = new CompletableFuture<Void>();
        var batches = new ConcurrentLinkedQueue<Integer>();
        var world = Thread.currentThread();
        try (var buffer = new BeltWriteBuffer(rows -> {
            assertNotSame(world, Thread.currentThread());
            batches.add(rows.size());
            start.countDown();
            disk.orTimeout(10, TimeUnit.SECONDS).join();
        })) {
            try {
                var first = buffer.offer(List.of(row(48)), 64);
                assertTrue(start.await(5, TimeUnit.SECONDS));
                var second = buffer.offer(List.of(row(7)), 64);
                var third = buffer.offer(List.of(row(8), row(1)), 64);
                assertFalse(first.isDone());
                assertFalse(second.isDone());
                assertFalse(third.isDone());
                assertNull(buffer.offer(List.of(row(1)), 64));
                assertNull(buffer.offer(List.of(row(1)), Integer.MAX_VALUE));
                assertNull(buffer.offer(List.of(row(1)), Integer.MIN_VALUE));
                assertEquals(List.of(1), List.copyOf(batches));
                disk.complete(null);
                buffer.flush();
                assertTrue(first.isDone() && second.isDone() && third.isDone());
                assertEquals(List.of(1, 3), List.copyOf(batches));
                buffer.offer(List.of(row(64)), 64).get(5, TimeUnit.SECONDS);
            } finally {
                disk.complete(null);
            }
        }
    }

    @Test void markedModifiedAndOversizedGroupsRemainSynchronous() throws Exception {
        try (var buffer = new BeltWriteBuffer(rows -> fail("unsafe admission"))) {
            assertNull(buffer.offer(List.of(row(2)), 0));
            assertNull(buffer.offer(List.of(row(0)), 64));
            assertNull(buffer.offer(List.of(row(12), row(5)), 16));
            assertNull(buffer.offer(List.of(row(64), row(1)), 64));
            var tagged = row(1);
            tagged.entry().tag().getCompound("stack").put("components", new CompoundTag());
            assertNull(buffer.offer(List.of(row(1), tagged), 64));
            var legacy = row(1);
            legacy.entry().tag().put(BeltDebits.SOURCE, new CompoundTag());
            assertNull(buffer.offer(List.of(legacy), 64));
            var parcel = row(1);
            parcel.entry().tag().getCompound("stack").putString("id", "create:cardboard_package_12x10");
            assertNull(buffer.offer(List.of(parcel), 64));
        }
    }

    @Test void failedForcePoisonsLaterGroupsAndSaveBoundary() throws Exception {
        var calls = new AtomicInteger();
        var started = new CountDownLatch(1);
        var unblock = new CompletableFuture<Void>();
        try (var buffer = new BeltWriteBuffer(rows -> {
            calls.incrementAndGet();
            started.countDown();
            unblock.orTimeout(10, TimeUnit.SECONDS).join();
            throw new IOException("lost storage");
        })) {
            try {
                var first = buffer.offer(List.of(row(1)), 64);
                assertTrue(started.await(5, TimeUnit.SECONDS));
                var second = buffer.offer(List.of(row(1)), 64);
                unblock.complete(null);
                assertThrows(IOException.class, buffer::flush);
                assertThrows(CompletionException.class, first::join);
                assertThrows(CompletionException.class, second::join);
                assertThrows(IOException.class, () -> buffer.offer(List.of(row(2)), 64));
                assertEquals(1, calls.get());
            } finally {
                unblock.complete(null);
            }
        }
    }

    @Test void concurrentLevelsCloseAndReopenExactlyOnce(@TempDir Path dir) throws Exception {
        var ids = ConcurrentHashMap.<UUID>newKeySet();
        try (var admissions = new FreightAdmissions(new FreightJournal(dir));
             var buffer = new BeltWriteBuffer(admissions::admitWithdrawn);
             var levels = Executors.newFixedThreadPool(8)) {
            var start = new CountDownLatch(1);
            var tasks = new ArrayList<Future<?>>();
            for (int i = 0; i < 8; i++) {
                tasks.add(levels.submit(() -> {
                    start.await();
                    for (int n = 0; n < 12; n++) {
                        var rows = List.of(row(2), row(3), row(4));
                        for (var r : rows) { assertTrue(ids.add(r.entry().id())); }
                        if (buffer.offer(rows, 64) == null) { admissions.admitWithdrawn(rows); }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (var task : tasks) { task.get(30, TimeUnit.SECONDS); }
        }
        assertEquals(288, ids.size());
        try (var reopened = new FreightAdmissions(new FreightJournal(dir))) {
            reopened.recover(route::equals, new HashSet<>(), entry -> assertTrue(ids.remove(entry.id())));
        }
        assertTrue(ids.isEmpty());
    }
}
