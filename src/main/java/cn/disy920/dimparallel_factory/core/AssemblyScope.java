package cn.disy920.dimparallel_factory.core;

/** Only the moving thread can suppress drops, and only in its source/destination levels. */
public final class AssemblyScope {
    private static final ThreadLocal<AssemblyScope> ACTIVE = new ThreadLocal<>();
    private final Object source;
    private final Object target;
    private final AssemblyScope parent;

    private AssemblyScope(Object source, Object target, AssemblyScope parent) {
        this.source = source;
        this.target = target;
        this.parent = parent;
    }

    public static boolean contains(Object level) {
        for (var scope = ACTIVE.get(); scope != null; scope = scope.parent) {
            if (level == scope.source || level == scope.target) {
                return true;
            }
        }
        return false;
    }

    public static void move(Object source, Object target, Runnable body) {
        var previous = ACTIVE.get();
        ACTIVE.set(new AssemblyScope(source, target, previous));
        try {
            body.run();
        } finally {
            if (previous == null) {
                ACTIVE.remove();
            } else {
                ACTIVE.set(previous);
            }
        }
    }
}
