package cn.disy920.dimparallel_factory.core;

import java.util.Objects;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;

/** 使用所属 RandomSequences 的锁，串行访问共享的具名随机序列。 */
public final class SynchronizedRandomSource implements RandomSource {
    private final RandomSource delegate;
    private final Object lock;

    public SynchronizedRandomSource(RandomSource delegate, Object lock) {
        this.delegate = Objects.requireNonNull(delegate);
        this.lock = Objects.requireNonNull(lock);
    }

    @Override
    public RandomSource fork() { synchronized (lock) { return delegate.fork(); } }

    @Override
    public PositionalRandomFactory forkPositional() { synchronized (lock) { return delegate.forkPositional(); } }

    @Override
    public void setSeed(long seed) { synchronized (lock) { delegate.setSeed(seed); } }

    @Override
    public int nextInt() { synchronized (lock) { return delegate.nextInt(); } }

    @Override
    public int nextInt(int bound) { synchronized (lock) { return delegate.nextInt(bound); } }

    @Override
    public long nextLong() { synchronized (lock) { return delegate.nextLong(); } }

    @Override
    public boolean nextBoolean() { synchronized (lock) { return delegate.nextBoolean(); } }

    @Override
    public float nextFloat() { synchronized (lock) { return delegate.nextFloat(); } }

    @Override
    public double nextDouble() { synchronized (lock) { return delegate.nextDouble(); } }

    @Override
    public double nextGaussian() { synchronized (lock) { return delegate.nextGaussian(); } }
}
