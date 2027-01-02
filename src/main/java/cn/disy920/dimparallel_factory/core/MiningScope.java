package cn.disy920.dimparallel_factory.core;

/** One Ultimine capture per call. Never retain a world or a collector on a pooled worker. */
public final class MiningScope {
    private static final ThreadLocal<MiningScope> CURRENT = new ThreadLocal<>();
    private final Object level;
    public boolean isBreakingBlock;
    public int tempBlockDroppedXp;
    public Object tempBlockDropsList;

    private MiningScope(Object level) {
        this.level = level;
    }

    public static MiningScope enter(Object level) {
        MiningScope previous = CURRENT.get();
        if (previous == null || !previous.isBreakingBlock) {
            CURRENT.set(new MiningScope(level));
        }
        return previous;
    }

    public static void leave(MiningScope previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }

    public static MiningScope current(Object ignoredReceiver) {
        return CURRENT.get();
    }

    public static boolean collects(Object ignoredReceiver, Object level) {
        MiningScope scope = CURRENT.get();
        return scope != null && scope.isBreakingBlock && scope.level == level;
    }
}
