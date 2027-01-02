package cn.disy920.dimparallel_factory.core;

/** Execution time only. The queue delay is a consequence of scheduling, not part of the workload. */
final class DimensionTickCost {
    private static final long MILLIS = 1_000_000L;
    private long estimate;

    long nanos() {
        return estimate == 0 ? MILLIS : estimate;
    }

    void record(long elapsedNanos) {
        long sample = Math.max(1, elapsedNanos);
        if (estimate == 0) {
            estimate = Math.min(50 * MILLIS, sample);
            return;
        }
        // Smooth isolated stalls but follow sustained changes, including throttled ticks.
        long ceiling = Math.max(10 * MILLIS, 4 * estimate);
        estimate += (Math.min(sample, ceiling) - estimate) / 8;
    }
}
