package cn.disy920.dimparallel_factory.factory.performance;

import java.util.Arrays;
import java.util.Optional;

/** 使用固定大小的缓冲区，滚动记录单个已加载维度每刻的实际耗时。 */
public final class FactoryTickSamples {
    public record Snapshot(int count, double averageNanos, long p95Nanos, long maxNanos) {}
    private final long[] samples;
    private int next;
    private int count;

    public FactoryTickSamples(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        samples = new long[capacity];
    }

    public synchronized void record(long nanos) {
        if (nanos < 0) {
            throw new IllegalArgumentException("duration must be nonnegative");
        }
        samples[next] = nanos;
        next = (next + 1) % samples.length;
        count = Math.min(count + 1, samples.length);
    }

    public synchronized Optional<Snapshot> snapshot() {
        if (count == 0) {
            return Optional.empty();
        }
        long[] sorted = Arrays.copyOf(samples, count);
        Arrays.sort(sorted);
        double sum = 0;
        for (long sample : sorted) sum += sample;
        int p95 = (int) Math.ceil(count * 0.95) - 1;
        return Optional.of(new Snapshot(count, sum / count, sorted[p95], sorted[count - 1]));
    }
}
