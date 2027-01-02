package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.FactoryPlayers;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerList.class)
abstract class FactoryPlayerListMixin {
    @Inject(method = "save", at = @At("HEAD"))
    private void dimparallel_factory$beforeSavingPlayer(ServerPlayer player, CallbackInfo ci) {
        if (FactoryPlayers.enabled()) {
            IndependentFactories.acquire(player.serverLevel());
        }
    }

    @Inject(method = "remove", at = @At("HEAD"))
    private void dimparallel_factory$beforeRemoval(ServerPlayer player, CallbackInfo ci) {
        FactoryPlayers.release(player);
    }

    @Inject(method = "respawn", at = @At("HEAD"))
    private void dimparallel_factory$beforeReplacement(ServerPlayer player, boolean alive, Entity.RemovalReason reason,
            CallbackInfoReturnable<ServerPlayer> cir) {
        FactoryPlayers.release(player);
    }
}
