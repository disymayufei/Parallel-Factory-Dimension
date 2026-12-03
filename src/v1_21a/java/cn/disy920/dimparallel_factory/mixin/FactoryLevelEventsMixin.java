package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.performance.FactoryHeatControl;
import cn.disy920.dimparallel_factory.factory.performance.FactoryTickMonitor;

import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = EventHooks.class, remap = false)
abstract class FactoryLevelEventsMixin {
    @Inject(method = "fireLevelTickPre", at = @At("HEAD"), cancellable = true)
    private static void dimparallel_factory$beginLevel(Level level, BooleanSupplier haveTime, CallbackInfo ci) {
        if (level instanceof ServerLevel serverLevel) {
            FactoryTickMonitor.beginLevel(serverLevel);
            if (FactoryHeatControl.simulationPaused(serverLevel)) {
                ci.cancel();
            }
        }
    }

    @Inject(method = "fireLevelTickPost", at = @At("HEAD"), cancellable = true)
    private static void dimparallel_factory$skipPausedCallbacks(Level level, BooleanSupplier haveTime, CallbackInfo ci) {
        if (level instanceof ServerLevel serverLevel && FactoryHeatControl.simulationPaused(serverLevel)) {
            FactoryTickMonitor.endLevel(serverLevel);
            ci.cancel();
        }
    }

    @Inject(method = "fireLevelTickPost", at = @At("RETURN"))
    private static void dimparallel_factory$finishLevel(Level level, BooleanSupplier haveTime, CallbackInfo ci) {
        if (level instanceof ServerLevel serverLevel) {
            FactoryTickMonitor.endLevel(serverLevel);
        }
    }
}
