package cn.disy920.dimparallel_factory.core;

import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

public interface CreateLogisticsEndpoint {
    // Create 的 BlockEntityBehaviour 已提供此方法。
    Level getWorld();

    default void dimparallel_factory$updateEndpoint(@Nullable UUID network, boolean supplier) {
        if (getWorld() instanceof ServerLevel level) {
            CreateLogisticsRoutes.LOADED.update(this, level, network, supplier);
        }
    }
}
