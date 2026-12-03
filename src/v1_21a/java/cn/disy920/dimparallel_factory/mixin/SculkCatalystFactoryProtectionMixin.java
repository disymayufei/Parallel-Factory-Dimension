package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.SculkCatalystBlockEntity;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 幽匿催发体无法蔓延时，保留死亡生物掉落的经验。 */
@Mixin(SculkCatalystBlockEntity.CatalystListener.class)
public abstract class SculkCatalystFactoryProtectionMixin {
    @Inject(method = "handleGameEvent", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$protectCatalyst(ServerLevel level, Holder<GameEvent> event,
                                             GameEvent.Context context, Vec3 position,
                                             CallbackInfoReturnable<Boolean> cir) {
        if (event.is(GameEvent.ENTITY_DIE) && !FactoryProtection.permitsEnvironment(level, "sculk_spread")) {
            cir.setReturnValue(false);
        }
    }
}
