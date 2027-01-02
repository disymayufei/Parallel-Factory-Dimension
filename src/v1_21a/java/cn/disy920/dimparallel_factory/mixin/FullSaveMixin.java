package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.FullSaveBatch;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProgressListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MinecraftServer.class)
abstract class FullSaveMixin {
    @WrapMethod(method = "saveAllChunks")
    private boolean dimparallel_factory$overlapWrites(boolean quiet, boolean flush, boolean force, Operation<Boolean> save) {
        var server = (MinecraftServer)(Object)this;
        IndependentFactories.beforeSave(server);
        try (var scope = IndependentFactories.saving(server)) {
            if (!flush || !force || !DimParallelConfig.overlapChunkWrites || !DimensionTickCoordinator.isEnabled()
                    || Thread.currentThread() != server.getRunningThread() || FullSaveBatch.active()) {
                return save.call(quiet, flush, force);
            }
            var batch = new FullSaveBatch();
            boolean saved;
            try (batch) {
                batch.submit(server);
                saved = save.call(quiet, flush, force);
            }
            return saved && batch.succeeded();
        }
    }

    @WrapOperation(method = "saveAllChunks", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;save(Lnet/minecraft/util/ProgressListener;ZZ)V"))
    private void dimparallel_factory$timeLevel(ServerLevel level, ProgressListener progress, boolean flush, boolean skip,
            Operation<Void> save) {
        if (!flush || !FullSaveBatch.active()) {
            save.call(level, progress, flush, skip);
            return;
        }
        long start = System.nanoTime();
        save.call(level, progress, flush, skip);
        LogUtils.getLogger().info("[factory-flush] level={} saveMs={}", level.dimension().location(),
            (System.nanoTime() - start) / 1_000_000L);
    }
}
