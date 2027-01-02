package cn.disy920.dimparallel_factory.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.function.BooleanSupplier;

/**
 * One FIFO per world. Only the server admits work. The consumer is the world owner,
 * either a simulation or the server between simulations. Never hold the queue lock
 * across a game callback, including cancellation of an outstanding mod request.
 */
final class FactoryInputQueue<K> {
    enum Turn { SIMULATION, SERVER, HANDOFF }
    static final BooleanSupplier SERVER_ONLY = () -> false;

    private record Input<K>(K session, BooleanSupplier local, Runnable action, Runnable discard) {}

    private final ArrayDeque<Input<K>> queue = new ArrayDeque<>();
    private final IdentityHashMap<K, Integer> counts = new IdentityHashMap<>();
    private final int perPlayer;
    private final int capacity;

    FactoryInputQueue(int perPlayer, int capacity) {
        if (perPlayer < 1 || capacity < perPlayer) {
            throw new IllegalArgumentException("Invalid factory input limits");
        }
        this.perPlayer = perPlayer;
        this.capacity = capacity;
    }

    synchronized boolean offer(K session, BooleanSupplier local, Runnable action, Runnable discard) {
        int count = counts.getOrDefault(session, 0);
        if (count >= perPlayer || queue.size() == capacity) {
            return false;
        }
        counts.put(session, count + 1);
        queue.addLast(new Input<>(session, local, action, discard));
        return true;
    }

    synchronized int size() {
        return queue.size();
    }

    private synchronized Input<K> peek() {
        return queue.peekFirst();
    }

    private synchronized void take(Input<K> head) {
        if (queue.peekFirst() != head) {
            throw new IllegalStateException("Concurrent consumers of the same factory input");
        }
        queue.removeFirst();
        counts.compute(head.session, (ignored, count) -> count == 1 ? null : count - 1);
    }

    /** A command cannot overtake a click, and a click cannot overtake a command. */
    int drain(Turn turn, int limit) {
        return drain(turn, limit, () -> false);
    }

    /**
     * When two server tasks have local actions between them, complete the short gap on the
     * owner as well. Requiring another simulation per alternation stalls mixed mod traffic.
     * Never evaluate a menu or block predicate until the preceding inputs have been applied.
     */
    int drain(Turn turn, int limit, BooleanSupplier exhausted) {
        int done = 0;
        int initial = Math.min(size(), limit);
        while (done < initial) {
            var head = peek();
            if (head == null || (done > 0 && exhausted.getAsBoolean())) {
                break;
            }
            if (turn == Turn.SIMULATION && !head.local.getAsBoolean()) {
                break;
            }
            if (turn == Turn.SERVER && head.local.getAsBoolean()
                    && (done == 0 || !serverTaskWithin(initial - done))) {
                break;
            }
            take(head);
            head.action.run();
            done++;
        }
        return done;
    }

    private synchronized boolean serverTaskWithin(int count) {
        for (var input : queue) {
            if (count-- == 0) {
                break;
            }
            if (input.local == SERVER_ONLY) {
                return true;
            }
        }
        return false;
    }

    /** Called only while the server owns the world. Session identity changes on every transfer. */
    void discard(K session) {
        var cancelled = new ArrayList<Runnable>();
        synchronized (this) {
            if (counts.remove(session) == null) {
                return;
            }
            queue.removeIf(input -> {
                if (input.session == session) {
                    cancelled.add(input.discard);
                    return true;
                }
                return false;
            });
        }
        cancelled.forEach(Runnable::run);
    }
}
