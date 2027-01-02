package cn.disy920.dimparallel_factory.factory.performance;

import java.util.Arrays;

/** 仅采样维度线程写入。嵌套调用时暂停父类别，返回后继续，避免一个区间计入两项。 */
public final class DimensionTimings {
    public enum Kind { MOB, MACHINE, CHUNK, PHYSICS, LOCK, OTHER }
    private final long[] totals = new long[Kind.values().length];
    private Kind[] stack = new Kind[8];
    private long[] costs = new long[8];
    private int depth;
    private long last;

    public void enter(Kind kind) { enter(kind,System.nanoTime()); }

    void enter(Kind kind, long now) {
        if (depth == stack.length) {
            stack = Arrays.copyOf(stack,depth*2);
            costs = Arrays.copyOf(costs,depth*2);
        }
        if (depth > 0) {
            costs[depth-1] += now-last;
        }
        stack[depth] = kind;
        costs[depth++] = 0;
        last = now;
    }

    public long exit() { return exit(System.nanoTime()); }

    long exit(long now) {
        long cost = costs[--depth] + (now-last);
        totals[stack[depth].ordinal()] += cost;
        last = now;
        return cost;
    }

    public long[] summary(long elapsed) {
        long[] result = totals.clone();
        long measured = 0;
        for (long nanos : totals) {
            measured += nanos;
        }
        result[Kind.OTHER.ordinal()] = Math.max(0,elapsed-measured);
        return result;
    }
}
