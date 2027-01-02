package cn.disy920.dimparallel_factory.core;

import static cn.disy920.dimparallel_factory.core.FactoryInputQueue.Turn.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(10)
class FactoryInputQueueTest {
    private static final Runnable UNUSED = () -> fail("Unexpected queue callback");
    private record Session(int player) {}

    @Test
    void samePlayerNewConnectionHasASeparateQuotaAndCancellationScope() {
        var queue = new FactoryInputQueue<Session>(2, 3);
        var first = new Session(1);
        var next = new Session(1);
        List<Integer> order = new ArrayList<>();
        assertTrue(queue.offer(first, () -> false, UNUSED, () -> {
            assertFalse(Thread.holdsLock(queue));
            order.add(1);
        }));
        assertTrue(queue.offer(first, () -> true, UNUSED, () -> order.add(2)));
        assertFalse(queue.offer(first, () -> true, UNUSED, UNUSED));
        assertTrue(queue.offer(next, () -> true, () -> order.add(3), UNUSED));
        assertFalse(queue.offer(next, () -> true, UNUSED, UNUSED));
        queue.discard(first);
        queue.discard(first);
        assertEquals(1, queue.size());
        assertEquals(1, queue.drain(SIMULATION, 1));
        assertEquals(List.of(1, 2, 3), order);
        assertTrue(queue.offer(next, () -> true, () -> {}, UNUSED));
        assertTrue(queue.offer(next, () -> true, () -> {}, UNUSED));
    }

    @Test
    void mainAndSimulationAlternateWithoutSkippingAnOlderActionFromAnotherPlayer() {
        var queue = new FactoryInputQueue<Integer>(10, 10);
        List<Integer> order = new ArrayList<>();
        var localMenu = new AtomicBoolean(false);
        queue.offer(1, () -> true, () -> order.add(1), UNUSED);
        queue.offer(2, () -> false, () -> {
            order.add(2);
            localMenu.set(true);
        }, UNUSED);
        queue.offer(2, localMenu::get, () -> order.add(3), UNUSED);
        queue.offer(1, () -> true, () -> order.add(4), UNUSED);
        queue.offer(1, () -> false, () -> order.add(5), UNUSED);
        assertEquals(0, queue.drain(SERVER, 10));
        assertEquals(1, queue.drain(SIMULATION, 10));
        assertEquals(1, queue.drain(SERVER, 10));
        assertEquals(1, queue.drain(SIMULATION, 1));
        assertEquals(2, queue.drain(HANDOFF, 10));
        assertEquals(List.of(1, 2, 3, 4, 5), order);
    }

    @Test
    void serverBridgesOnlySmallGapsAndLeavesTrailingLocalWorkForSimulation() {
        var queue = new FactoryInputQueue<Integer>(8, 8);
        List<Integer> order = new ArrayList<>();
        queue.offer(1, () -> true, () -> order.add(1), UNUSED);
        queue.offer(1, FactoryInputQueue.SERVER_ONLY, () -> order.add(2), UNUSED);
        queue.offer(2, () -> true, () -> order.add(3), UNUSED);
        queue.offer(2, FactoryInputQueue.SERVER_ONLY, () -> order.add(4), UNUSED);
        queue.offer(1, () -> true, () -> order.add(5), UNUSED);
        assertEquals(0, queue.drain(SERVER, 8));
        assertEquals(1, queue.drain(SIMULATION, 8));
        assertEquals(3, queue.drain(SERVER, 8));
        assertEquals(1, queue.drain(SIMULATION, 8));
        assertEquals(List.of(1, 2, 3, 4, 5), order);
    }

    @Test
    void serverCanStopBetweenCallbacksWithoutLosingOrderOrScanningPastTheBatch() {
        var queue = new FactoryInputQueue<Integer>(8, 8);
        List<Integer> order = new ArrayList<>();
        queue.offer(1, FactoryInputQueue.SERVER_ONLY, () -> order.add(1), UNUSED);
        queue.offer(1, FactoryInputQueue.SERVER_ONLY, () -> order.add(2), UNUSED);
        queue.offer(1, () -> true, () -> order.add(3), UNUSED);
        queue.offer(1, FactoryInputQueue.SERVER_ONLY, () -> order.add(4), UNUSED);
        assertEquals(1, queue.drain(SERVER, 8, () -> !order.isEmpty()));
        assertEquals(1, queue.drain(SERVER, 2));
        assertEquals(1, queue.drain(SIMULATION, 8));
        assertEquals(1, queue.drain(SERVER, 8));
        assertEquals(List.of(1, 2, 3, 4), order);
    }

    @Test
    void transferDuringCommandDiscardsOnlyTheOldPlayersRemainingPackets() {
        var queue = new FactoryInputQueue<Integer>(5, 5);
        List<Integer> order = new ArrayList<>();
        queue.offer(1, () -> false, () -> {
            order.add(1);
            queue.discard(1);
        }, UNUSED);
        queue.offer(1, () -> true, UNUSED, () -> order.add(2));
        queue.offer(2, () -> false, () -> order.add(3), UNUSED);
        assertEquals(2, queue.drain(SERVER, 10));
        assertEquals(List.of(1, 2, 3), order);
        assertEquals(0, queue.size());
    }

    @Test
    void admissionDuringACallbackNeverBlocksAndDoesNotExtendTheCurrentBatch() throws Exception {
        var queue = new FactoryInputQueue<Integer>(1, 1);
        var started = new CompletableFuture<Void>();
        var admitted = new CompletableFuture<Void>();
        queue.offer(1, () -> {
            assertFalse(Thread.holdsLock(queue));
            return true;
        }, () -> {
            assertFalse(Thread.holdsLock(queue));
            started.complete(null);
            admitted.orTimeout(3, TimeUnit.SECONDS).join();
        }, UNUSED);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var first = pool.submit(() -> queue.drain(SIMULATION, 10));
            started.get(3, TimeUnit.SECONDS);
            assertTrue(queue.offer(1, () -> true, () -> {}, UNUSED));
            admitted.complete(null);
            assertEquals(1, first.get());
            assertEquals(1, queue.drain(SIMULATION, 10));
        }
    }
}
