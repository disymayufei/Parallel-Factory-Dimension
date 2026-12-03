package cn.disy920.dimparallel_factory.core;

public final class CompatibilityPolicy {
    private CompatibilityPolicy() {}

    public static boolean allowParallelTicking(boolean configured, boolean c2meThreadingGuardLoaded) {
        return configured && !c2meThreadingGuardLoaded;
    }
}
