package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.core.FactoryPlayers;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Obtain the target before removal from the source, including command and mod teleports. */
@Mixin({Entity.class, ServerPlayer.class})
abstract class FactoryTransitionMixin {
    @Inject(method = "changeDimension", at = @At("HEAD"))
    private void dimparallel_factory$transition(DimensionTransition destination, CallbackInfoReturnable<Entity> ci) {
        if (IndependentFactories.enabled() && ((Entity)(Object)this).level() instanceof ServerLevel source) {
            IndependentFactories.acquire(source);
            IndependentFactories.acquire(destination.newLevel());
            if ((Object)this instanceof ServerPlayer player) {
                FactoryPlayers.release(player);
            }
        }
    }
}
