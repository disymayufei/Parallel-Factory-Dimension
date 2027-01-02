package cn.disy920.dimparallel_factory.factory;

import cn.disy920.dimparallel_factory.factory.performance.FactoryCadence;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.WorldData;

/** 工厂独享模拟时间，天气、昼夜和服务器命令队列仍由原版管理。 */
public final class FactoryLevelData extends DerivedLevelData {
    private final int openedAt;
    private final FactoryCadence cadence = new FactoryCadence();
    private Clock clock;
    private volatile boolean skippingPhysics;

    public boolean skippingPhysics() {
        return skippingPhysics;
    }

    public void skippingPhysics(boolean skipped) {
        skippingPhysics = skipped;
    }

    FactoryLevelData(WorldData world, int openedAt) {
        super(world, world.overworldData());
        this.openedAt = openedAt;
        // 首次载入旧存档时延续原时间，避免重置已有机器的绝对时间戳。
        clock = new Clock(super.getGameTime());
    }

    /** Chunk and stock-link initialization can lag behind the first scheduled redstone edge. */
    public boolean starting(int serverTick) {
        return Integer.compareUnsigned(serverTick - openedAt, 200) < 0;
    }

    void restore(DimensionDataStorage storage) {
        Clock initial = clock;
        clock = storage.computeIfAbsent(new SavedData.Factory<>(() -> initial,
            (tag, registries) -> Clock.load(tag, initial.time)), "dimparallel_factory_clock");
    }

    @Override
    public long getGameTime() {
        return clock.time;
    }

    public void advanceSimulation() {
        clock.advance();
    }

    public FactoryCadence cadence() {
        return cadence;
    }

    static final class Clock extends SavedData {
        private static final String KEY = "GameTime";
        private volatile long time;

        Clock(long time) {
            this.time = time;
            setDirty();
        }

        static Clock load(CompoundTag tag, long fallback) {
            return new Clock(tag.contains(KEY, Tag.TAG_LONG) ? tag.getLong(KEY) : fallback);
        }

        void advance() {
            time++;
            setDirty();
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putLong(KEY, time);
            return tag;
        }
    }
}
