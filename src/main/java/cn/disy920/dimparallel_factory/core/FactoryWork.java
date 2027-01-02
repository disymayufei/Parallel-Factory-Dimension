package cn.disy920.dimparallel_factory.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;

/**
 * A server-owned set of outstanding world operations. A worker runs one simulation and
 * any queued requests for that world in order. It never blocks on another pool job.
 * Only the owner thread admits work, takes it back, or publishes the results.
 */
final class FactoryWork<K> {
    private static final ThreadLocal<List<Runnable>> OUTPUT = new ThreadLocal<>();

    private static final class Slot {
        final List<Runnable> output = new ArrayList<>();
        CompletableFuture<Void> tail = CompletableFuture.completedFuture(null);
        boolean simulation;
        CompletableFuture<Void> wakeup;
    }

    final ServerCalls<K> calls;
    private final Map<K, Slot> slots = new ConcurrentHashMap<>();
    private final Thread owner = Thread.currentThread();
    private final Executor executor;
    private final int limit;
    private final ArrayDeque<Runnable> waiting = new ArrayDeque<>();
    private int runners;

    FactoryWork(Executor executor, int limit) {
        this(executor, limit, new ServerCalls<>());
    }

    FactoryWork(Executor executor, int limit, ServerCalls<K> calls) {
        this.calls = calls;
        if (limit < 1) {
            throw new IllegalArgumentException("No independent worker capacity");
        }
        this.executor = executor;
        this.limit = limit;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Only the server thread may transfer ownership of a factory");
        }
    }

    /** Enqueue publications in the scope of this particular tick. No other worker can flush them. */
    static void publish(Runnable action) {
        var output = OUTPUT.get();
        if (output == null) {
            action.run();
        } else {
            output.add(action);
        }
    }

    static boolean inWorker() {
        return OUTPUT.get() != null;
    }

    private static <T> T scoped(Slot slot, Supplier<T> work) {
        OUTPUT.set(slot.output);
        try {
            return work.get();
        } finally {
            OUTPUT.remove();
        }
    }

    boolean busy(K key) {
        return slots.containsKey(key);
    }

    boolean simulating(K key) {
        checkOwner();
        var slot = slots.get(key);
        return slot != null && slot.simulation;
    }

    boolean available(K key) {
        checkOwner();
        var slot = slots.get(key);
        return slot == null || slot.tail.isDone();
    }

    boolean empty() {
        return slots.isEmpty();
    }

    void wakeOnCompletion(K key) {
        checkOwner();
        var slot = slots.get(key);
        if (slot != null && slot.tail != slot.wakeup) {
            slot.wakeup = slot.tail;
            slot.tail.whenComplete((unused, error) -> LockSupport.unpark(owner));
        }
    }

    boolean start(K key, Runnable work) {
        checkOwner();
        var slot = new Slot();
        slot.simulation = true;
        if (slots.putIfAbsent(key, slot) != null) {
            return false;
        }
        try {
            slot.tail = CompletableFuture.runAsync(() -> scoped(slot, () -> {
                work.run();
                return null;
            }), this::dispatch);
        } catch (Throwable rejected) {
            slots.remove(key, slot);
            throw rejected;
        }
        return true;
    }

    <T> CompletableFuture<T> request(K key, Supplier<T> work) {
        checkOwner();
        if (calls.servicing()) {
            throw new IllegalStateException("Cannot schedule a nested factory request from a factory callback");
        }
        var slot = slots.computeIfAbsent(key, ignored -> new Slot());
        var before = slot.tail;
        var result = before.thenApplyAsync(unused -> scoped(slot, work), executor);
        // A failed read is reported to its caller. A failed simulation poisons the entire chain.
        slot.tail = result.handle((value, failure) -> (Void)null).thenCompose(ignored -> before);
        // Cancelling or completing a caller's future must never release ownership early.
        return result.copy();
    }

    /** Wait only for this key. No queue monitor is held while a worker is running. */
    boolean acquire(K key) {
        checkOwner();
        var slot = slots.get(key);
        if (slot == null) {
            return false;
        }
        if (calls.servicing() && !slot.tail.isDone()) {
            if (calls.yielded(key)) {
                return false;
            }
            throw new IllegalStateException("A factory callback cannot acquire an active world");
        }
        try {
            calls.await(slot.tail);
        } catch (RuntimeException | Error failure) {
            if (slot.tail.isDone()) {
                slots.remove(key, slot);
            }
            throw failure;
        }
        // A callback serviced by await can have harvested this same, now-complete slot.
        if (!slots.remove(key, slot)) {
            return false;
        }
        for (var action : slot.output) {
            action.run();
        }
        return slot.simulation;
    }

    /** A publication can return the very same world to the pool. A synchronous
     * caller needs the final handoff, not just the first completed slot. */
    boolean reclaim(K key) {
        boolean simulated = false;
        do {
            simulated |= acquire(key);
        } while (!calls.servicing() && busy(key));
        return simulated;
    }

    /** Standalone idle reads may not outlive their server phase. A read appended
     * to an independent simulation already shares the simulation's ownership. */
    void finishReads() {
        checkOwner();
        boolean progressed;
        do {
            progressed = false;
            for (var entry : slots.entrySet()) {
                if (entry.getValue().simulation) {
                    continue;
                }
                if (calls.servicing()) {
                    throw new IllegalStateException("Cannot join reads in a world callback");
                }
                // A publication can change a later slot before the iterator reaches it.
                if (slots.get(entry.getKey()) == entry.getValue()) {
                    acquire(entry.getKey());
                    progressed = true;
                }
            }
        } while (progressed && !slots.isEmpty());
    }

    void collect(boolean wait, java.util.function.Consumer<K> completed) {
        checkOwner();
        if (wait && calls.servicing()) {
            throw new IllegalStateException("Cannot save or replace worlds inside a factory callback");
        }
        calls.serveCalls();
        Throwable failure = null;
        // Publishing a completed slot can schedule a request absent from this snapshot.
        // A full barrier must settle that request even if another simulation already failed.
        do {
            for (K key : List.copyOf(slots.keySet())) {
                Slot slot = slots.get(key);
                if (slot == null || (!wait && !slot.tail.isDone())) {
                    continue;
                }
                try {
                    if (acquire(key)) {
                        completed.accept(key);
                    }
                } catch (RuntimeException | Error problem) {
                    if (failure == null) {
                        failure = problem;
                    } else if (failure != problem) {
                        failure.addSuppressed(problem);
                    }
                }
            }
            if (wait) {
                calls.drain();
            }
        } while (wait && !slots.isEmpty());
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof RuntimeException problem) {
            throw problem;
        }
    }

    // At most limit runners in the ordinary pool. Newer rounds queue behind older ones.
    private synchronized void dispatch(Runnable task) {
        if (runners >= limit) {
            waiting.addLast(task);
            return;
        }
        runners++;
        try {
            executor.execute(() -> {
                Runnable next = task;
                while (next != null) {
                    next.run(); // CompletableFuture records user failures, including Errors.
                    next = takeNext();
                }
            });
        } catch (Throwable rejected) {
            runners--;
            throw rejected;
        }
    }

    private synchronized Runnable takeNext() {
        Runnable next = waiting.pollFirst();
        if (next == null) {
            runners--;
        }
        return next;
    }
}
