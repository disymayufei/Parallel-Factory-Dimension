package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.permission.FactoryAdmission;
import cn.disy920.dimparallel_factory.factory.travel.FactoryTravel;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 先解析存档中的工厂维度，避免原版提前将其替换为主世界。 */
@Mixin(PlayerList.class)
public abstract class PlayerListFactoryLoginMixin {
    @Shadow @Final private MinecraftServer server;

    @ModifyVariable(method = "placeNewPlayer", at = @At(value = "STORE"), ordinal = 0)
    private ResourceKey<Level> dimparallel_factory$returnRevokedMember(ResourceKey<Level> savedDimension,
            Connection connection, ServerPlayer player, CommonListenerCookie cookie) {
        if (!cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()) {
            return savedDimension;
        }
        var service = FactoryRuntime.require(server);
        String id = savedDimension.location().toString();
        if (service.ownerOf(id).isEmpty()) {
            return savedDimension;
        }
        boolean operator = server.getProfilePermissions(player.getGameProfile()) >= 2;
        if (FactoryAdmission.mayStay(service, id, player.getUUID(), operator)) {
            return savedDimension;
        }
        return FactoryTravel.restoreRevokedLogin(player).orElse(savedDimension);
    }

    @Inject(method = "placeNewPlayer", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/MinecraftServer;getLevel(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/server/level/ServerLevel;"), cancellable = true)
    private void dimparallel_factory$admitSavedFactory(Connection connection, ServerPlayer player, CommonListenerCookie cookie,
                                               CallbackInfo ci, @Local ResourceKey<Level> savedDimension) {
        if (!cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()) {
            return;
        }
        var service = FactoryRuntime.require(server);
        boolean operator = server.getProfilePermissions(player.getGameProfile()) >= 2;
        var result = FactoryAdmission.check(service, savedDimension.location().toString(), player.getUUID(), operator,
            () -> FactoryRuntime.loader(server).load(savedDimension).isPresent());
        if (result == FactoryAdmission.Result.NOT_FACTORY) {
            var level = server.getLevel(savedDimension);
            if (level == null || !(level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator) || operator) {
                return;
            }
            result = FactoryAdmission.Result.DENIED;
        }
        if (result == FactoryAdmission.Result.FULL || result == FactoryAdmission.Result.DENIED) {
            Component reason = Component.literal(FactoryAdmission.message(result));
            connection.send(new ClientboundDisconnectPacket(reason));
            connection.disconnect(reason);
            ci.cancel();
        }
    }
}
