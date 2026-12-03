package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;

import java.util.List;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSetBorderCenterPacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderLerpSizePacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderSizePacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderWarningDelayPacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderWarningDistancePacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 拦截主世界全局广播的边界数据包，避免覆盖工厂玩家的边界。 */
@Mixin(PlayerList.class)
public abstract class PlayerListFactoryBorderMixin {
    @Shadow @Final private List<ServerPlayer> players;

    @Redirect(method = "sendLevelInfo", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/MinecraftServer;overworld()Lnet/minecraft/server/level/ServerLevel;"))
    private ServerLevel dimparallel_factory$initialBorder(MinecraftServer server, ServerPlayer player, ServerLevel target) {
        return isFactory(target) ? target : server.overworld();
    }

    @Inject(method = "sendLevelInfo", at = @At("TAIL"))
    private void dimparallel_factory$clearFactoryClientWeather(ServerPlayer player, ServerLevel target, CallbackInfo ci) {
        if (!isFactory(target)) {
            return;
        }
        player.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.STOP_RAINING, 0.0F));
        player.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.RAIN_LEVEL_CHANGE, 0.0F));
        player.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.THUNDER_LEVEL_CHANGE, 0.0F));
    }

    @Inject(method = "broadcastAll(Lnet/minecraft/network/protocol/Packet;)V", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$filterGlobalBorder(Packet<?> packet, CallbackInfo ci) {
        if (!cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()) {
            return;
        }
        if (!(packet instanceof ClientboundSetBorderCenterPacket || packet instanceof ClientboundSetBorderLerpSizePacket
                || packet instanceof ClientboundSetBorderSizePacket || packet instanceof ClientboundSetBorderWarningDelayPacket
                || packet instanceof ClientboundSetBorderWarningDistancePacket)) {
            return;
        }
        ci.cancel();
        for (ServerPlayer player : players) {
            if (!isFactory(player.serverLevel())) {
                player.connection.send(packet);
            }
        }
    }

    private static boolean isFactory(ServerLevel level) {
        return cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled() && level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator;
    }
}
