package cn.disy920.dimparallel_factory.factory.performance;

import java.util.Optional;
import java.util.OptionalDouble;

/** Completion timestamps and the corresponding local game clock. No reads of a running world. */
public final class FactoryCadence {
    public enum Mode { MAIN, JOINED_WORKER, INDEPENDENT_EMPTY, INDEPENDENT_PLAYERS }

    public record Snapshot(Mode mode, OptionalDouble ticksPerSecond) {}

    private static final long WINDOW = 5_000_000_000L;
    private static final int CAPACITY = 101;
    private final long[] ends = new long[CAPACITY];
    private final long[] times = new long[CAPACITY];
    private int next;
    private int size;
    private Mode latest;

    public synchronized void record(long now, long time, Mode mode) {
        if (size > 0 && time < times[(next + CAPACITY - 1) % CAPACITY]) {
            size = 0;
        }
        latest = mode;
        ends[next] = now;
        times[next] = time;
        next = (next + 1) % CAPACITY;
        size = Math.min(size + 1, CAPACITY);
    }

    /** Count actual simulation steps, excluding heat throttling and frozen rounds. */
    public synchronized Optional<Snapshot> snapshot(long now) {
        if (size == 0) {
            return Optional.empty();
        }
        int last = (next + CAPACITY - 1) % CAPACITY;
        if (now - ends[last] >= WINDOW) {
            return Optional.of(new Snapshot(latest, OptionalDouble.of(0)));
        }
        int first = (next + CAPACITY - size) % CAPACITY;
        while (first != last && now - ends[first] > WINDOW) {
            first = (first + 1) % CAPACITY;
        }
        long elapsed = now - ends[first];
        var rate = elapsed > 0 && first != last
            ? OptionalDouble.of((times[last] - times[first]) * 1e9 / elapsed)
            : OptionalDouble.empty();
        return Optional.of(new Snapshot(latest, rate));
    }
}
