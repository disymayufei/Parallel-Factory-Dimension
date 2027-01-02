package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.performance.FactoryHeatControl;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerTickRateManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerTickRateManager.class)
abstract class FactoryClientClockMixin {
    @Shadow @Final private MinecraftServer server;

    // A worker must see one clock state from the beginning through the end of its tick.
    // Sprint also calls setFrozen before its first accelerated tick.
    @Inject(method = {"setFrozen", "setTickRate"}, at = @At("HEAD"))
    private void dimparallel_factory$settleFactoryClocks(CallbackInfo ci) {
        IndependentFactories.quiesce(server);
    }

    // 原版会向所有玩家广播全局 /tick 变更，锁定工厂中的玩家也会收到。
    @Inject(method = {"updateStateToClients", "updateStepTicks"}, at = @At("RETURN"))
    private void dimparallel_factory$restoreLocalFreeze(CallbackInfo ci) {
        if (DimensionTickCoordinator.serverFeaturesEnabled()) {
            FactoryHeatControl.syncClientClocks(server, true);
        }
    }
}
