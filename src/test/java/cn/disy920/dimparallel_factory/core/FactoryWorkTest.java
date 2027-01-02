package cn.disy920.dimparallel_factory.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(15)
class FactoryWorkTest {
    @Test
    void targetedHandoffIncludesSameWorldFollowupAndPublishesOnce() {
        var worlds = new FactoryWork<Integer>(Runnable::run, 1);
        var published = new AtomicInteger();
        worlds.start(1, () -> FactoryWork.publish(() -> worlds.request(1, () -> {
            FactoryWork.publish(published::incrementAndGet);
            return null;
        })));
        assertTrue(worlds.reclaim(1));
        assertFalse(worlds.busy(1));
        assertEquals(1, published.get());
    }

    @Test
    void phaseBoundaryJoinsCancelledReadsButNotIndependentSimulations() {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var worlds = new FactoryWork<Integer>(pool, 1);
            var release = new CountDownLatch(1);
            var started = new CountDownLatch(1);
            var published = new AtomicInteger();
            try {
                worlds.start(1, () -> await(release));
                var read = worlds.request(2, () -> {
                    started.countDown();
                    worlds.calls.callOwner(2, () -> assertTrue(worlds.busy(2)));
                    FactoryWork.publish(published::incrementAndGet);
                    return 1;
                });
                await(started);
                assertTrue(read.cancel(false));
                worlds.finishReads();
                assertEquals(1, published.get());
                assertFalse(worlds.busy(2));
                assertTrue(worlds.busy(1));
            } finally {
                release.countDown();
                worlds.collect(true, key -> {});
            }
        }
    }

    @Test
    void fullBarrierIncludesRequestsSubmittedByPublicationsEvenAfterFailure() {
        var worlds = new FactoryWork<Integer>(Runnable::run, 1);
        var delivered = new ArrayList<Integer>();
        worlds.start(1, () -> FactoryWork.publish(() -> worlds.request(2, () -> {
            FactoryWork.publish(() -> delivered.add(2));
            return null;
        })));
        worlds.start(3, () -> { throw new IllegalStateException("bad tick"); });
        var failure = assertThrows(CompletionException.class, () -> worlds.collect(true, delivered::add));
        assertInstanceOf(IllegalStateException.class, failure.getCause());
        assertTrue(worlds.empty());
        assertEquals(List.of(1, 2), delivered);
    }

    @Test
    void nonblockingCollectionLeavesFollowupForAnotherPass() {
        var worlds = new FactoryWork<Integer>(Runnable::run, 1);
        var delivered = new ArrayList<Integer>();
        worlds.start(1, () -> FactoryWork.publish(() -> worlds.start(2, () -> {})));
        worlds.collect(false, delivered::add);
        assertEquals(List.of(1), delivered);
        assertTrue(worlds.busy(2));
        worlds.collect(true, delivered::add);
        assertEquals(List.of(1, 2), delivered);
    }

    @Test
    void blockingServerCallYieldsOnlyItsOwnWorldAndNeverPublishesTheTickEarly() {
        var owner = Thread.currentThread();
        var ready = new CountDownLatch(1);
        var start = new CountDownLatch(1);
        var order = new ArrayList<Integer>();
        try (var pool = Executors.newFixedThreadPool(1)) {
            var worlds = new FactoryWork<Integer>(pool, 1);
            worlds.start(1, () -> {
                FactoryWork.publish(() -> order.add(3));
                ready.countDown();
                await(start);
                worlds.calls.callOwner(1, () -> {
                    assertSame(owner, Thread.currentThread());
                    assertFalse(worlds.acquire(1));
                    assertTrue(worlds.busy(1));
                    assertThrows(IllegalStateException.class, () -> worlds.acquire(2));
                    assertThrows(IllegalStateException.class, () -> worlds.collect(true, k -> fail()));
                    order.add(1);
                });
                order.add(2);
            });
            await(ready);
            worlds.start(2, () -> {});
            start.countDown();
            assertTrue(worlds.acquire(1));
            assertEquals(List.of(1, 2, 3), order);
            assertTrue(worlds.acquire(2));
        }
    }

    @Test
    void idleRequestsCanWaitForServerFuturesAndObserveBlockingFailures() {
        try (var pool = Executors.newFixedThreadPool(1)) {
            var worlds = new FactoryWork<String>(pool, 1);
            var request = worlds.request("slow", () -> {
                var failure = assertThrows(CompletionException.class, () ->
                    worlds.calls.callOwner("slow", () -> { throw new IllegalArgumentException("callback"); }));
                assertEquals("callback", failure.getCause().getMessage());
                return CompletableFuture.supplyAsync(() -> {
                    assertThrows(IllegalStateException.class, () -> worlds.acquire("slow"));
                    assertTrue(worlds.busy("slow"));
                    return 32;
                }, worlds.calls::enqueueFuture).join();
            });
            assertEquals(32, worlds.calls.await(request));
            assertFalse(worlds.acquire("slow"));
            assertTrue(worlds.empty());
        }
    }

    @Test
    void callbackCanAcquireCompletedSlotWithoutDoublePublication() {
        try (var pool = Executors.newFixedThreadPool(1)) {
            var worlds = new FactoryWork<String>(pool, 1);
            var release = new CountDownLatch(1);
            var published = new AtomicInteger();
            worlds.start("world", () -> {
                FactoryWork.publish(published::incrementAndGet);
                await(release);
            });
            worlds.calls.enqueueFuture(() -> {
                release.countDown();
                long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                while (!worlds.available("world") && System.nanoTime() < end) {
                    Thread.onSpinWait();
                }
                assertTrue(worlds.acquire("world"));
            });
            assertFalse(worlds.acquire("world"));
            assertEquals(1, published.get());
            assertTrue(worlds.empty());
        }
    }

    @Test
    void earlyWorkerExitCannotDropUnjoinedFutureOrPublishTwice() {
        try (var pool = Executors.newFixedThreadPool(1)) {
            var worlds = new FactoryWork<Integer>(pool, 1);
            var executed = new AtomicInteger();
            worlds.start(7, () -> worlds.calls.enqueueFuture(executed::incrementAndGet));
            worlds.wakeOnCompletion(7);
            worlds.collect(true, k -> assertEquals(7, k));
            worlds.calls.serveCalls();
            worlds.calls.serveCalls();
            assertEquals(1, executed.get());
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS), "timed out");
        } catch (InterruptedException ex) {
            throw new AssertionError(ex);
        }
    }

    @Test
    void noEarlyPublicationOrDuplicateSimulationAndIdleRequestsAreOrdered() {
        var owner = Thread.currentThread();
        var start = new CountDownLatch(1);
        var end = new CountDownLatch(1);
        var order = new ArrayList<Integer>();
        try (var pool = Executors.newFixedThreadPool(3)) {
            var worlds = new FactoryWork<Integer>(pool, 2);
            assertTrue(worlds.start(1, () -> {
                assertTrue(FactoryWork.inWorker());
                FactoryWork.publish(() -> {
                    assertSame(owner, Thread.currentThread());
                    order.add(3);
                });
                start.countDown();
                await(end);
                order.add(0);
            }));
            await(start);
            try {
                assertFalse(worlds.start(1, () -> fail("duplicate")));
                var request = worlds.request(1, () -> order.add(1));
                var second = worlds.request(1, () -> order.add(2));
                worlds.collect(false, k -> fail("published while active"));
                assertFalse(request.isDone());
                assertFalse(second.isDone());
                assertTrue(order.isEmpty());
                assertTrue(worlds.busy(1));
            } finally {
                end.countDown();
            }
            assertTrue(worlds.acquire(1));
            assertFalse(worlds.acquire(1));
            assertEquals(List.of(0, 1, 2, 3), order);
            assertFalse(FactoryWork.inWorker());
        }
    }

    @Test
    void cancellationDoesNotReleaseTheWorldAndOneReadFailureDoesNotPoisonOtherReads() {
        var start = new CountDownLatch(1);
        var end = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var worlds = new FactoryWork<String>(pool, 1);
            var job = worlds.request("level", () -> {
                start.countDown();
                await(end);
                return 1;
            });
            await(start);
            try {
                assertTrue(job.cancel(true));
                worlds.collect(false, k -> fail());
                assertTrue(worlds.busy("level"));
                assertFalse(worlds.start("level", () -> fail()));
            } finally {
                end.countDown();
            }
            var bad = worlds.request("level", () -> {
                throw new IllegalArgumentException("read");
            });
            var good = worlds.request("level", () -> 5);
            assertFalse(worlds.acquire("level"));
            assertThrows(CompletionException.class, bad::join);
            assertEquals(5, good.join());
            assertTrue(worlds.empty());
        }
    }

    @Test
    void failedSimulationDoesNotPublishAndFullBarrierStillSettlesOtherWorlds() {
        var completed = new ArrayList<Integer>();
        var ran = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var worlds = new FactoryWork<Integer>(pool, 1);
            worlds.start(1, () -> {
                FactoryWork.publish(() -> fail("partial output"));
                throw new IllegalStateException("tick");
            });
            var request = worlds.request(1, ran::incrementAndGet);
            worlds.start(2, ran::incrementAndGet);
            var error = assertThrows(CompletionException.class, () -> worlds.collect(true, completed::add));
            assertInstanceOf(IllegalStateException.class, error.getCause());
            assertTrue(request.isCompletedExceptionally());
            assertEquals(List.of(2), completed);
            assertEquals(1, ran.get());
            assertTrue(worlds.empty());
            assertFalse(CompletableFuture.supplyAsync(FactoryWork::inWorker, pool).join());
        }
    }

    @Test
    void reservesForegroundCapacityAndNeverWaitsAcrossWorkers() {
        var started = new CountDownLatch(2);
        var end = new CountDownLatch(1);
        var count = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(3)) {
            var worlds = new FactoryWork<Integer>(pool, 2);
            for (int i = 0; i < 100; i++) {
                assertTrue(worlds.start(i, () -> {
                    count.incrementAndGet();
                    started.countDown();
                    await(end);
                }));
            }
            try {
                await(started);
                CompletableFuture.runAsync(() -> {
                    assertFalse(FactoryWork.inWorker());
                    assertThrows(IllegalStateException.class, () -> worlds.acquire(1));
                }, pool).orTimeout(2, TimeUnit.SECONDS).join();
                assertEquals(2, count.get());
            } finally {
                end.countDown();
            }
            var completed = new ArrayList<Integer>();
            worlds.collect(true, completed::add);
            assertEquals(100, count.get());
            assertEquals(100, completed.size());
            assertTrue(worlds.empty());
        }
    }

    @Test
    void rejectedSubmissionDoesNotStrandAnUnfinishedSlot() {
        var worlds = new FactoryWork<Integer>(job -> {
            throw new RejectedExecutionException();
        }, 1);
        assertThrows(RejectedExecutionException.class, () -> worlds.start(1, () -> fail()));
        assertTrue(worlds.empty());
    }
}
