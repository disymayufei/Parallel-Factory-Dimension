package cn.disy920.dimparallel_factory.core;

/** Railways uses these as temporary call-chain state, including nested navigation calls. */
public final class RailwayFlags {
    private static final ThreadLocal<RailwayFlags> LOCAL = ThreadLocal.withInitial(RailwayFlags::new);

    public boolean trackEdgeTemporarilyFlipped;
    public boolean trackEdgeCarriageTravelling;
    public boolean temporarilySkipSwitches;
    public boolean largeGhastFireballExplosion;
    public boolean tickInstantly;
    public int signalPropagatorCallDepth;
    public int navigationCallDepth;

    public static RailwayFlags current() {
        var level = LevelBatches.worker();
        return level == null ? LOCAL.get() : level.railwayFlags;
    }

    void clear() {
        trackEdgeTemporarilyFlipped = false;
        trackEdgeCarriageTravelling = false;
        temporarilySkipSwitches = false;
        largeGhastFireballExplosion = false;
        tickInstantly = false;
        signalPropagatorCallDepth = 0;
        navigationCallDepth = 0;
    }
}
