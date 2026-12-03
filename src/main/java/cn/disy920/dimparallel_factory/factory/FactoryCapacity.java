package cn.disy920.dimparallel_factory.factory;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** 以原子操作为运行中或启动中的工厂预留名额，确认卸载后才释放。 */
public final class FactoryCapacity {
    public static final int DEFAULT_LIMIT = 20;
    public static final String FULL_MESSAGE = "工厂维度加载数量已达到最大，请等待其他玩家离开后再行进入";
    private final Set<String> active = new HashSet<>();
    private int limit;

    public FactoryCapacity(int limit) { setLimit(limit); }

    public synchronized boolean reserve(String dimension) {
        Objects.requireNonNull(dimension);
        if (active.contains(dimension)) {
            return true;
        }
        if (active.size() >= limit) {
            return false;
        }
        return active.add(dimension);
    }

    public synchronized void stopConfirmed(String dimension) { active.remove(dimension); }

    public synchronized int inUse() { return active.size(); }

    public synchronized void setLimit(int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("Factory limit must be positive");
        }
        this.limit = limit;
    }
}
