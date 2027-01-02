package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.FactoryPlayers;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.RelativeMovement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Commands can move a passenger and add a destination ticket before changeDimension runs. */
@Mixin(ServerPlayer.class)
abstract class FactoryPlayerTravelMixin {
    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z", at = @At("HEAD"))
    private void dimparallel_factory$beforeTicket(ServerLevel level, double x, double y, double z,
            Set<RelativeMovement> relative, float yaw, float pitch, CallbackInfoReturnable<Boolean> cir) {
        if (IndependentFactories.enabled()) {
            IndependentFactories.acquire(((ServerPlayer)(Object)this).serverLevel());
            IndependentFactories.acquire(level);
        }
    }

    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDFF)V", at = @At("HEAD"))
    private void dimparallel_factory$beforeDismount(CallbackInfo ci) {
        if (FactoryPlayers.enabled()) {
            IndependentFactories.acquire(((ServerPlayer)(Object)this).serverLevel());
        }
    }

    @Inject(method = "setServerLevel", at = @At("HEAD"))
    private void dimparallel_factory$beforeReassignment(ServerLevel level, CallbackInfo ci) {
        var player = (ServerPlayer)(Object)this;
        if (IndependentFactories.enabled() && player.serverLevel() != level) {
            FactoryPlayers.release(player);
            IndependentFactories.acquire(level);
        }
    }
}
