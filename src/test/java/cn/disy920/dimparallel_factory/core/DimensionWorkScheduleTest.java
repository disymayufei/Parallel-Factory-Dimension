package cn.disy920.dimparallel_factory.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DimensionWorkScheduleTest {
    @Test
    void queuesOnlyReadyWorldsAndOrdersCompetingRequestsWithoutParkingWorkers() {
        var ready = new ArrayDeque<Runnable>();
        var result = new ArrayList<String>();
        var schedule = new DimensionWorkSchedule<String>(ready::add, 3);
        schedule.submit("B", Set.of("A"), 1, () -> result.add("B"));
        schedule.submit("C", Set.of("A"), 1, () -> result.add("C"));
        schedule.submit("A", Set.of("B"), 10, () -> result.add("A"));
        schedule.submit("D", Set.of(), 2, () -> result.add("D"));
        schedule.start();
        assertEquals(2, ready.size());
        ready.removeLast().run();
        while (!ready.isEmpty()) {
            ready.remove().run();
        }
        schedule.await();
        assertEquals(List.of("B", "C", "A", "D"), result);
    }

    @Test
    void failedTickPreventsDependentInventoryAccess() {
        var ready = new ArrayDeque<Runnable>();
        var schedule = new DimensionWorkSchedule<String>(ready::add, 1);
        var independent = new AtomicInteger();
        schedule.submit("A", Set.of(), 1, () -> { throw new IllegalStateException("failed"); });
        schedule.submit("B", Set.of("A"), 2, () -> fail("read after failed supplier tick"));
        schedule.submit("D", Set.of(), 1, independent::incrementAndGet);
        schedule.start();
        ready.remove().run();
        assertTrue(ready.isEmpty());
        assertInstanceOf(IllegalStateException.class, assertThrows(CompletionException.class, schedule::await).getCause());
        assertEquals(1, independent.get());
    }

    private static void waitFor(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException interrupted) {
            throw new AssertionError(interrupted);
        }
    }

    @Test
    void heavyWorldRunsAlongsideTenLightWorldsWithOnlyTwoPoolSubmissions() {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var submissions = new AtomicInteger();
            var schedule = new DimensionWorkSchedule<Integer>(r -> {
                submissions.incrementAndGet();
                pool.execute(r);
            }, 2);
            var started = new CountDownLatch(1);
            var finished = new CountDownLatch(10);
            var lightWorker = new AtomicReference<Thread>();
            for (int i = 0; i < 10; i++) {
                schedule.submit(i, Set.of(), 1, () -> {
                    waitFor(started);
                    lightWorker.compareAndSet(null, Thread.currentThread());
                    assertSame(lightWorker.get(), Thread.currentThread());
                    finished.countDown();
                });
            }
            schedule.submit(10, Set.of(), 10, () -> {
                started.countDown();
                waitFor(finished);
                assertNotSame(lightWorker.get(), Thread.currentThread());
            });
            schedule.start();
            schedule.await();
            assertEquals(2, submissions.get());
        }
    }

    @Test
    void sharedSourcesKeepTheirOrderAndForkWhenReleased() {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var schedule = new DimensionWorkSchedule<String>(pool, 2);
            var phase = new AtomicInteger();
            var together = new CountDownLatch(2);
            schedule.submit("parent", Set.of("a", "b"), 1, phase::incrementAndGet);
            for (var child : List.of("a", "b")) {
                schedule.submit(child, Set.of(), 9, () -> {
                    assertEquals(1, phase.get());
                    together.countDown();
                    waitFor(together);
                });
            }
            schedule.submit("consumer", Set.of("a", "b"), 1, phase::incrementAndGet);
            schedule.start();
            schedule.await();
            assertEquals(2, phase.get());
        }
    }

    @Test
    void manyWorldsUseStableCostOrderAndRunExactlyOnce() {
        var queue = new ArrayDeque<Runnable>();
        var schedule = new DimensionWorkSchedule<Integer>(queue::add, 16);
        var order = new ArrayList<Integer>();
        for (int i = 0; i < 100; i++) {
            int index = i;
            schedule.submit(i, Set.of(), i < 84 ? 5 : 100, () -> order.add(index));
        }
        schedule.start();
        assertEquals(16, queue.size());
        queue.forEach(Runnable::run);
        schedule.await();
        assertEquals(100, order.size());
        for (int i = 0; i < 100; i++) {
            assertEquals((i + 84) % 100, order.get(i));
        }
    }

    @Test
    void estimatesAdaptButOneStallDoesNotOutrankASustainedHeavyWorld() {
        var small = new DimensionTickCost();
        var large = new DimensionTickCost();
        for (int i = 0; i < 100; i++) {
            small.record(1_000_000);
            large.record(10_000_000);
        }
        small.record(5_000_000_000L);
        assertTrue(small.nanos() < large.nanos());
        for (int i = 0; i < 20; i++) {
            small.record(10_000_000);
            large.record(1_000_000);
        }
        assertTrue(small.nanos() > large.nanos());
    }
}
