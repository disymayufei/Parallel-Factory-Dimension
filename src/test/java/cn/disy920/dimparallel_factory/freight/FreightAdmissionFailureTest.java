package cn.disy920.dimparallel_factory.freight;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FreightAdmissionFailureTest {
    @TempDir Path dir;
    private static final UUID FIRST = new UUID(1, 1);
    private static final UUID NEXT = new UUID(1, 2);

    private static CompoundTag cargo(int n) {
        var tag = new CompoundTag();
        tag.putUUID("route", FIRST);
        tag.putUUID("owner", FIRST);
        tag.putUUID("session", FIRST);
        tag.putLong("sequence", n);
        tag.putString("description", "order " + n);
        return tag;
    }

    private void verify(UUID... expected) throws IOException {
        var ids = new HashSet<>(List.of(expected));
        try (var log = new FreightAdmissions(new FreightJournal(dir))) {
            log.recover(x -> true, new HashSet<>(), entry -> assertTrue(ids.remove(entry.id())));
        }
        assertTrue(ids.isEmpty());
    }

    @Test
    void failedForceDoesNotExposeAnAdmissionEvenIfTheWriteActuallyLanded() throws Exception {
        try (var log = new FreightAdmissions(new FreightJournal(dir)); var pool = Executors.newFixedThreadPool(5)) {
            log.admit(FIRST, cargo(1));
            var gate = new TestChannel(log);
            gate.failAfterSync = true;
            try {
                var futures = new java.util.ArrayList<Future<?>>();
                for (int i = 2; i <= 6; i++) {
                    int index = i;
                    futures.add(pool.submit(() -> {
                        assertThrows(IOException.class, () -> log.admit(new UUID(1, index), cargo(index)));
                    }));
                }
                assertTrue(gate.inside.await(10, TimeUnit.SECONDS));
                for (int i = 2; i <= 6; i++) {
                    assertFalse(log.complete(new UUID(1, i)));
                }
                assertTrue(futures.stream().noneMatch(Future::isDone));
                gate.release.countDown();
                for (var future : futures) {
                    future.get(10, TimeUnit.SECONDS);
                }
                assertThrows(IOException.class, () -> log.admit(NEXT, cargo(2)));
            } finally {
                gate.release.countDown();
            }
        }
        verify(FIRST);
    }

    @Test
    void arrivalDuringAnAppendSharesTheSameForceAndTheSameFailureBoundary() throws Exception {
        for (boolean fail : new boolean[]{false, true}) {
            Path folder = dir.resolve(fail ? "fail" : "success");
            var journal = new FreightJournal(folder);
            var third = new UUID(1, 3);
            try (var log = new FreightAdmissions(journal); var pool = Executors.newFixedThreadPool(2)) {
                log.admit(FIRST, cargo(1));
                var gate = new TestChannel(log);
                gate.failAfterSync = fail;
                gate.holdWrite = true;
                var lock = FreightAdmissions.class.getDeclaredField("append");
                lock.setAccessible(true);
                var append = (java.util.concurrent.locks.ReentrantLock)lock.get(log);
                try {
                    var one = pool.submit(() -> {
                        log.admit(NEXT, cargo(2));
                        return true;
                    });
                    assertTrue(gate.written.await(10, TimeUnit.SECONDS));
                    var two = pool.submit(() -> {
                        log.admit(third, cargo(3));
                        return true;
                    });
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                    while (!append.hasQueuedThreads() && System.nanoTime() < deadline) {
                        Thread.sleep(1);
                    }
                    assertTrue(append.hasQueuedThreads());
                    gate.continueWrite.countDown();
                    assertTrue(gate.inside.await(10, TimeUnit.SECONDS));
                    assertEquals(2, gate.writes);
                    assertFalse(one.isDone());
                    assertFalse(two.isDone());
                    gate.release.countDown();
                    for (var result : List.of(one, two)) {
                        if (fail) {
                            var error = assertThrows(ExecutionException.class, () -> result.get(10, TimeUnit.SECONDS));
                            assertInstanceOf(IOException.class, error.getCause());
                        } else {
                            assertTrue(result.get(10, TimeUnit.SECONDS));
                        }
                    }
                    assertEquals(1, gate.forces);
                } finally {
                    gate.continueWrite.countDown();
                    gate.release.countDown();
                }
            }
            var expected = new HashSet<>(fail ? List.of(FIRST) : List.of(FIRST, NEXT, third));
            try (var restored = new FreightAdmissions(journal)) {
                restored.recover(x -> true, new HashSet<>(), e -> assertTrue(expected.remove(e.id())));
            }
            assertTrue(expected.isEmpty());
        }
    }

    @Test
    void interruptionAfterAPartialWriteRepairsTheRangeAndPreservesTheFlag() throws Exception {
        try (var log = new FreightAdmissions(new FreightJournal(dir))) {
            log.admit(FIRST, cargo(1));
            var gate = new TestChannel(log);
            gate.cut = true;
            try {
                assertThrows(ClosedByInterruptException.class, () -> log.admit(NEXT, cargo(2)));
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
            assertFalse(log.complete(NEXT));
            assertThrows(IOException.class, () -> log.admit(NEXT, cargo(2)));
        }
        verify(FIRST);
    }

    @Test
    void closeWaitsForInFlightSyncAndRejectsAllLaterOrders() throws Exception {
        try (var log = new FreightAdmissions(new FreightJournal(dir)); var pool = Executors.newFixedThreadPool(2)) {
            log.admit(FIRST, cargo(1));
            var gate = new TestChannel(log);
            try {
                var call = pool.submit(() -> {
                    log.admit(NEXT, cargo(2));
                    return true;
                });
                assertTrue(gate.inside.await(10, TimeUnit.SECONDS));
                assertFalse(log.complete(NEXT));
                var entered = new CountDownLatch(1);
                var close = pool.submit(() -> {
                    entered.countDown();
                    log.close();
                    return true;
                });
                assertTrue(entered.await(10, TimeUnit.SECONDS));
                assertFalse(close.isDone());
                assertFalse(call.isDone());
                gate.release.countDown();
                assertTrue(call.get(10, TimeUnit.SECONDS));
                assertTrue(close.get(10, TimeUnit.SECONDS));
                assertThrows(IOException.class, () -> log.admit(UUID.randomUUID(), cargo(3)));
            } finally {
                gate.release.countDown();
            }
        }
        verify(FIRST, NEXT);
    }

    @Test
    void externalTruncationNeverExtendsWithImplicitZerosOrAcknowledgesAnotherOrder() throws Exception {
        try (var log = new FreightAdmissions(new FreightJournal(dir))) {
            log.admit(FIRST, cargo(1));
            Path path;
            try (var files = Files.list(dir)) {
                path = files.findFirst().orElseThrow();
            }
            try (var channel = FileChannel.open(path, java.nio.file.StandardOpenOption.WRITE)) {
                channel.truncate(FreightFrames.CAPACITY - 1);
            }
            assertThrows(IOException.class, () -> log.admit(NEXT, cargo(2)));
            assertFalse(log.complete(NEXT));
            assertEquals(FreightFrames.CAPACITY - 1, Files.size(path));
        }
        assertThrows(IOException.class, () -> verify(FIRST));
    }

    @Test
    void sevenBeltDebitsStayInvisibleUntilOneForceSucceedsAndFailTogether() throws Exception {
        for (var mode : List.of("ok", "force", "torn")) {
            var journal = new FreightJournal(dir.resolve(mode));
            var rows = new java.util.ArrayList<FreightAdmissions.Withdrawal>();
            for (int i = 2; i <= 8; i++) {
                var entry = new FreightFrames.Entry(new UUID(1, i), cargo(i));
                rows.add(new FreightAdmissions.Withdrawal(entry, FreightFrames.encode(entry)));
            }
            try (var log = new FreightAdmissions(journal); var executor = Executors.newSingleThreadExecutor()) {
                log.admit(FIRST, cargo(1));
                var channel = new TestChannel(log);
                channel.failAfterSync = mode.equals("force");
                channel.cut = mode.equals("torn");
                var call = executor.submit(() -> {
                    log.admitWithdrawn(rows);
                    return true;
                });
                try {
                    if (!channel.cut) {
                        assertTrue(channel.inside.await(10, TimeUnit.SECONDS));
                        assertEquals(1, channel.forces);
                        assertEquals(1, channel.writes);
                        assertFalse(call.isDone());
                        for (var row : rows) {
                            assertFalse(log.complete(row.entry().id()));
                        }
                    }
                } finally {
                    channel.release.countDown();
                }
                if (mode.equals("ok")) {
                    assertTrue(call.get(10, TimeUnit.SECONDS));
                    assertEquals(1, channel.forces);
                    for (var row : rows) {
                        assertTrue(log.complete(row.entry().id()));
                    }
                } else {
                    assertInstanceOf(IOException.class,
                            assertThrows(ExecutionException.class, () -> call.get(10, TimeUnit.SECONDS)).getCause());
                    assertThrows(IOException.class, () -> log.admit(NEXT, cargo(2)));
                }
            }
            try (var log = new FreightAdmissions(journal)) {
                var seen = new java.util.ArrayList<UUID>();
                log.recover(route -> true, new HashSet<>(), entry -> seen.add(entry.id()));
                assertEquals(mode.equals("ok") ? 8 : 1, seen.size());
                assertEquals(FIRST, seen.getFirst());
                if (mode.equals("ok")) {
                    assertEquals(rows.stream().map(row -> row.entry().id()).toList(), seen.subList(1, 8));
                }
            }
        }
    }

    // Instrument only an existing test file. The production code has no fault injection switches.
    private static final class TestChannel extends FileChannel {
        final FileChannel delegate;
        final CountDownLatch inside = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch written = new CountDownLatch(1);
        final CountDownLatch continueWrite = new CountDownLatch(1);
        boolean holdWrite;
        int writes;
        int forces;
        boolean failAfterSync;
        boolean cut;

        TestChannel(FreightAdmissions log) throws ReflectiveOperationException {
            var field = FreightAdmissions.class.getDeclaredField("channel");
            field.setAccessible(true);
            delegate = (FileChannel) field.get(log);
            field.set(log, this);
        }

        @Override public int write(ByteBuffer src) throws IOException {
            if (cut) {
                src.limit(src.position() + src.remaining() / 2);
                delegate.write(src);
                close();
                Thread.currentThread().interrupt();
                throw new ClosedByInterruptException();
            }
            int count = delegate.write(src);
            writes++;
            if (holdWrite && writes == 1) {
                written.countDown();
                try {
                    assertTrue(continueWrite.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException(e);
                }
            }
            return count;
        }

        @Override public void force(boolean metaData) throws IOException {
            assertFalse(metaData);
            forces++;
            delegate.force(metaData);
            inside.countDown();
            try {
                assertTrue(release.await(10, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException(e);
            }
            if (failAfterSync) {
                throw new IOException("Test failed after force");
            }
        }

        @Override protected void implCloseChannel() throws IOException { delegate.close(); }
        @Override public long position() throws IOException { return delegate.position(); }
        @Override public long size() throws IOException { return delegate.size(); }
        @Override public FileChannel position(long p) throws IOException { delegate.position(p); return this; }
        @Override public FileChannel truncate(long n) throws IOException { delegate.truncate(n); return this; }
        @Override public int read(ByteBuffer dst) { throw new AssertionError(); }
        @Override public int read(ByteBuffer dst, long p) { throw new AssertionError(); }
        @Override public int write(ByteBuffer src, long p) { throw new AssertionError(); }
        @Override public long read(ByteBuffer[] dst, int off, int len) { throw new AssertionError(); }
        @Override public long write(ByteBuffer[] src, int off, int len) { throw new AssertionError(); }
        @Override public long transferTo(long p, long n, WritableByteChannel to) { throw new AssertionError(); }
        @Override public long transferFrom(ReadableByteChannel from, long p, long n) { throw new AssertionError(); }
        @Override public MappedByteBuffer map(MapMode mode, long p, long n) { throw new AssertionError(); }
        @Override public FileLock lock(long p, long n, boolean shared) { throw new AssertionError(); }
        @Override public FileLock tryLock(long p, long n, boolean shared) { throw new AssertionError(); }
    }
}
