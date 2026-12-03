package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.permission.FactoryAdmission;

import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 原版解析已保存的重生维度前，先加载玩家有权进入的工厂。 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerFactoryRespawnMixin {
    @Inject(method = "findRespawnPositionAndUseSpawnBlock", at = @At("HEAD"))
    private void dimparallel_factory$loadRespawnFactory(boolean alive,
            DimensionTransition.PostDimensionTransition after, CallbackInfoReturnable<DimensionTransition> cir) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        if (!cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()) {
            return;
        }
        if (player.getRespawnPosition() == null) {
            return;
        }
        var server = player.getServer();
        var key = player.getRespawnDimension();
        var service = FactoryRuntime.require(server);
        if (service.ownerOf(key.location().toString()).isEmpty()) {
            return;
        }
        try {
            var result = FactoryAdmission.check(service, key.location().toString(), player.getUUID(), player.hasPermissions(2),
                () -> FactoryRuntime.loader(server).load(key).isPresent());
            if (result == FactoryAdmission.Result.FULL && player.connection != null) {
                player.sendSystemMessage(Component.literal(FactoryAdmission.message(result)));
            }
        } catch (RuntimeException failure) {
            LogUtils.getLogger().error("Unable to load factory respawn dimension {}; using vanilla fallback", key.location(), failure);
        }
    }
}
