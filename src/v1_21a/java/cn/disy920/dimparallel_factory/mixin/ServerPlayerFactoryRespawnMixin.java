package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.permission.FactoryAdmission;
import cn.disy920.dimparallel_factory.factory.travel.FactoryPortals;
import cn.disy920.dimparallel_factory.factory.travel.FactoryTravel;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.level.Level;

import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;

/** 原版解析已保存的重生维度前，先加载玩家有权进入的工厂。 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerFactoryRespawnMixin {
    @WrapMethod(method = "findRespawnPositionAndUseSpawnBlock")
    private DimensionTransition dimparallel_factory$loadRespawnFactory(boolean alive,
            DimensionTransition.PostDimensionTransition after, Operation<DimensionTransition> original) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        if (!cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()) {
            return original.call(alive, after);
        }
        if (player.getRespawnPosition() == null) {
            return original.call(alive, after);
        }
        var server = player.getServer();
        var key = player.getRespawnDimension();
        var service = FactoryRuntime.require(server);
        if (service.ownerOf(key.location().toString()).isEmpty()) {
            return original.call(alive, after);
        }
        // 首次离开末地走字幕确认后的存活重生，后续离开通过末地传送门解析重生方块。
        boolean endExit = player.level().dimension() == Level.END && (alive || !player.isDeadOrDying()
                && FactoryPortals.isEndExit(player.level(), player.portalProcess));
        boolean admitted = false;
        try {
            var result = FactoryAdmission.check(service, key.location().toString(), player.getUUID(), player.hasPermissions(2),
                () -> FactoryRuntime.loader(server).load(key).isPresent());
            admitted = result == FactoryAdmission.Result.ALLOWED;
            if ((result == FactoryAdmission.Result.FULL || endExit && result == FactoryAdmission.Result.DENIED) && player.connection != null) {
                player.sendSystemMessage(Component.literal(FactoryAdmission.message(result)));
            }
        } catch (RuntimeException failure) {
            LogUtils.getLogger().error("Unable to load factory respawn dimension {}; using vanilla fallback", key.location(), failure);
        }
        if (endExit && !admitted) {
            return FactoryTravel.endExitFallback(player, false, after);
        }
        var transition = original.call(alive, after);
        if (endExit && transition.newLevel() == server.overworld()) {
            return FactoryTravel.endExitFallback(player, transition.missingRespawnBlock(), transition.postDimensionTransition());
        }
        return transition;
    }
}
