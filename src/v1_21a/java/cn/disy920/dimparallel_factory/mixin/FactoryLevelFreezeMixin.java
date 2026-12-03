package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.performance.FactoryHeatControl;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class FactoryLevelFreezeMixin {
    @ModifyReturnValue(method = "tickRateManager", at = @At("RETURN"))
    private TickRateManager dimparallel_factory$factoryClock(TickRateManager vanilla) {
        return FactoryHeatControl.clock((ServerLevel) (Object) this, vanilla);
    }

    // 原版递归更新乘客时，不会再次检查世界时钟。
    @Inject(method = "tickPassenger", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$freezePassenger(Entity vehicle, Entity passenger, CallbackInfo ci) {
        if (!(passenger instanceof Player) && FactoryHeatControl.simulationPaused((ServerLevel) (Object) this)) {
            ci.cancel();
        }
    }
}
