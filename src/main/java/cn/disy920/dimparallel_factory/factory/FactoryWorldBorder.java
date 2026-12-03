package cn.disy920.dimparallel_factory.factory;

import cn.disy920.dimparallel_factory.mixin.BorderDelegateAccessor;
import cn.disy920.dimparallel_factory.mixin.WorldBorderAccessor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.border.BorderChangeListener;
import net.minecraft.world.level.border.WorldBorder;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/** 工厂边界独立于主世界；后续调整主世界边界不会改变它。 */
public final class FactoryWorldBorder {
    @SubscribeEvent
    public void onLoad(LevelEvent.Load event) {
        if (!cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)) {
            return;
        }
        WorldBorder border = level.getWorldBorder();
        WorldBorder overworldBorder = level.getServer().overworld().getWorldBorder();
        for (BorderChangeListener listener : ((WorldBorderAccessor) overworldBorder).dimparallel_factory$getListeners()) {
            if (listener instanceof BorderChangeListener.DelegateBorderChangeListener
                    && ((BorderDelegateAccessor) listener).dimparallel_factory$getTargetBorder() == border) {
                overworldBorder.removeListener(listener);
            }
        }
        border.setCenter(0.0, 0.0);
        border.setSize(FactoryTerrain.MAX_BLOCK_EXCLUSIVE - FactoryTerrain.MIN_BLOCK);
        // DerivedLevelData 在构造时会继承主世界的天气。
        level.setRainLevel(0.0F);
        level.setThunderLevel(0.0F);
    }
}
