package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.stats.ServerStatsCounter;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** 不同维度的机械手共用服务器的玩家数据表，首次构造进度时还会向所有模组注册监听器。 */
@Mixin(PlayerList.class)
abstract class PlayerListProgressMixin {
    @Unique
    private final Object dimparallel_factory$progressLock = new Object();

    @WrapMethod(method = "getPlayerAdvancements")
    private PlayerAdvancements dimparallel_factory$advancements(ServerPlayer player, Operation<PlayerAdvancements> original) {
        if (!DimensionTickCoordinator.isEnabled()) {
            return original.call(player);
        }
        // 不同 UUID 也可能写入同一个触发器。查表、初始化和发布必须作为一次操作完成。
        synchronized (dimparallel_factory$progressLock) {
            return original.call(player);
        }
    }

    @WrapMethod(method = "getPlayerStats")
    private ServerStatsCounter dimparallel_factory$stats(Player player, Operation<ServerStatsCounter> original) {
        if (!DimensionTickCoordinator.isEnabled()) {
            return original.call(player);
        }
        synchronized (dimparallel_factory$progressLock) {
            return original.call(player);
        }
    }
}
