package cn.disy920.dimparallel_factory.factory.performance;

import java.util.concurrent.TimeUnit;

/** 维度工作线程完成后，由服务器主线程读取耗时样本。 */
final class FactoryPressureStreak {
    private static final long THRESHOLD = TimeUnit.MILLISECONDS.toNanos(20);
    private static final long DURATION = TimeUnit.SECONDS.toNanos(60);
    private int lastTick;
    private boolean high, fulfilled;
    private long since, retryAfter;

    boolean nextSample(long activeTime, long cost) {
        return due(lastTick + 1, activeTime, cost);
    }

    boolean due(int tick, long activeTime, long cost) {
        boolean consecutive = high && tick == lastTick + 1;
        lastTick = tick;
        high = cost > THRESHOLD;
        if (!high || !consecutive) {
            since = activeTime;
            fulfilled = false;
            retryAfter = activeTime;
        }
        return high && !fulfilled && activeTime - since > DURATION && activeTime >= retryAfter;
    }

    void fulfilled() { fulfilled = true; }

    void retryLater(long now) { retryAfter = now + TimeUnit.SECONDS.toNanos(5); }
}
