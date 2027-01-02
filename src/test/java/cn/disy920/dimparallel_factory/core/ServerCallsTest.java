package cn.disy920.dimparallel_factory.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(15)
class ServerCallsTest {
    @Test
    void failedFutureHooksCannotAbortTheServerWaitOrStrandOtherWorkers() {
        var calls = new ServerCalls<String>();
        var failedAfter = new FutureTask<>(() -> 42) {
            @Override protected void done() {
                throw new IllegalStateException("test completion hook");
            }
        };
        var failedBefore = new FutureTask<>(() -> 1) {
            @Override public void run() {
                throw new IllegalArgumentException("test dispatch hook");
            }
        };
        var following = new CompletableFuture<Integer>();
        calls.enqueueFuture(failedAfter);
        calls.enqueueFuture(failedBefore);
        calls.enqueueFuture(() -> following.complete(7));
        assertEquals(7, calls.await(following));
        assertEquals(42, failedAfter.resultNow());
        assertTrue(failedBefore.isCancelled());
        assertFalse(calls.servicing());
    }

    @Test
    void contendedPhysicsLockAnswersTheHolderAndRestoresInterrupts() throws Exception {
        var owner = Thread.currentThread();
        var calls = new ServerCalls<String>();
        var lock = new ReentrantLock(true);
        var inside = new CountDownLatch(1);
        var answers = new AtomicInteger();
        try (var pool = Executors.newSingleThreadExecutor()) {
            var worker = pool.submit(() -> {
                calls.lock(lock);
                try {
                    inside.countDown();
                    var result = CompletableFuture.supplyAsync(() -> {
                        assertSame(owner, Thread.currentThread());
                        assertFalse(calls.yielded("world"));
                        assertThrows(IllegalStateException.class, () -> calls.lock(lock));
                        return answers.incrementAndGet();
                    }, calls::enqueueFuture);
                    assertEquals(1, result.get(3, TimeUnit.SECONDS));
                    calls.callOwner("world", () -> {
                        assertTrue(calls.yielded("world"));
                        assertFalse(calls.yielded("other"));
                        answers.incrementAndGet();
                    });
                } finally {
                    lock.unlock();
                }
                return null;
            });
            assertTrue(inside.await(3, TimeUnit.SECONDS));
            owner.interrupt();
            calls.lock(lock);
            try {
                assertTrue(Thread.interrupted());
                assertEquals(2, answers.get());
                calls.lock(lock);
                assertEquals(2, lock.getHoldCount());
                lock.unlock();
            } finally {
                lock.unlock();
            }
            worker.get(3, TimeUnit.SECONDS);
            assertFalse(lock.isLocked());
        }
    }

    @Test
    void joinedAndIndependentWorkersUseOneOwnerWithoutPublishingAnUnfinishedTick() {
        var calls = new ServerCalls<Integer>();
        var lock = new ReentrantLock();
        var replies = new AtomicInteger();
        var publications = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var worlds = new FactoryWork<Integer>(pool, 1, calls);
            worlds.start(1, () -> {
                FactoryWork.publish(publications::incrementAndGet);
                calls.lock(lock);
                try {
                    calls.callOwner(1, () -> {
                        assertFalse(worlds.acquire(1));
                        replies.incrementAndGet();
                    });
                } finally {
                    lock.unlock();
                }
            });
            var joined = CompletableFuture.runAsync(() -> {
                calls.lock(lock);
                try {
                    calls.callOwner(2, replies::incrementAndGet);
                } finally {
                    lock.unlock();
                }
            }, pool);
            calls.await(joined);
            assertEquals(0, publications.get());
            assertTrue(worlds.acquire(1));
            assertEquals(1, publications.get());
            assertEquals(2, replies.get());
        }
    }

    @Test
    void queuedFuturesAreDrainedInBoundedBatchesAndCannotReenterThePump() {
        var calls = new ServerCalls<Integer>();
        var replies = new AtomicInteger();
        for (int i = 0; i < 191; i++) {
            calls.enqueueFuture(() -> {
                assertTrue(calls.servicing());
                calls.serveCalls();
                assertThrows(IllegalStateException.class, calls::drain);
                replies.incrementAndGet();
            });
        }
        calls.serveCalls();
        assertEquals(64, replies.get());
        calls.drain();
        assertEquals(191, replies.get());
        assertFalse(calls.servicing());
    }
}
