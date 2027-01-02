package cn.disy920.dimparallel_factory.factory.permission;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

/** 通过可选的 Veil 数据包上下文接入权限检查，无需将 Sable 声明为硬依赖。 */
public final class FactorySablePacketGuard {
    private static final Logger LOGGER = LogUtils.getLogger();
    private FactorySablePacketGuard() {}

    public static boolean mayUse(Object context, String permission) {
        if (!cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()) {
            return true;
        }
        try {
            Class<?> type = Class.forName("foundry.veil.api.network.handler.PacketContext");
            var playerMethod = MethodHandles.publicLookup().findVirtual(type, "player", MethodType.methodType(Player.class));
            Object actor = playerMethod.invoke(context);
            if (actor instanceof ServerPlayer sender && PublicFactory.blocksPhysics(sender.level())) {
                sender.displayClientMessage(net.minecraft.network.chat.Component.literal(PublicFactory.physicsMessage(sender.level())), true);
                return false;
            }
            return actor instanceof ServerPlayer player && FactoryProtection.canPlayerPerform(player, permission);
        } catch (Throwable error) {
            if (error instanceof Error fatal && !(fatal instanceof LinkageError)) {
                throw fatal;
            }
            LOGGER.error("Cannot validate Sable packet permission; rejecting packet", error);
            return false;
        }
    }

    /** Simulated 直接放置时可能覆盖已有方块，且不会触发方块破坏事件。 */
    public static boolean mayReplaceBlocks(Object context, net.minecraft.core.BlockPos first,
                                           net.minecraft.core.BlockPos second) {
        if (!cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()) {
            return true;
        }
        try {
            Class<?> type = Class.forName("foundry.veil.api.network.handler.PacketContext");
            var playerMethod = MethodHandles.publicLookup().findVirtual(type, "player", MethodType.methodType(Player.class));
            Object actor = playerMethod.invoke(context);
            if (actor instanceof ServerPlayer sender && PublicFactory.blocksPhysics(sender.level())) {
                sender.displayClientMessage(net.minecraft.network.chat.Component.literal(PublicFactory.physicsMessage(sender.level())), true);
                return false;
            }
            if (!(actor instanceof ServerPlayer player)) {
                return false;
            }
            var level = player.serverLevel();
            if (!(level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)) {
                return true;
            }
            if (!level.hasChunkAt(first) || !level.hasChunkAt(second)) {
                return false;
            }
            if (level.getBlockState(first).isAir() && level.getBlockState(second).isAir()) {
                return true;
            }
            return FactoryProtection.canPlayerPerformAt(level, player, "break_block");
        } catch (Throwable error) {
            if (error instanceof Error fatal && !(fatal instanceof LinkageError)) {
                throw fatal;
            }
            LOGGER.error("Cannot validate Simulated placement targets; rejecting packet", error);
            return false;
        }
    }

    /** 拒绝更新时，也要解除此前已建立的物理约束。 */
    public static void stopSimulatedDrag(Object context) {
        try {
            Class<?> contextType = Class.forName("foundry.veil.api.network.handler.PacketContext");
            Object actor = MethodHandles.publicLookup().findVirtual(contextType, "player", MethodType.methodType(Player.class)).invoke(context);
            if (!(actor instanceof ServerPlayer player)) {
                return;
            }
            Class<?> handlerType = Class.forName("dev.simulated_team.simulated.content.physics_staff.PhysicsStaffServerHandler");
            Object handler = handlerType.getMethod("get", net.minecraft.server.level.ServerLevel.class).invoke(null, player.serverLevel());
            handlerType.getMethod("stopDragging", java.util.UUID.class).invoke(handler, player.getUUID());
        } catch (Throwable error) {
            if (error instanceof Error fatal && !(fatal instanceof LinkageError)) {
                throw fatal;
            }
            LOGGER.error("Cannot release denied Simulated physics staff drag", error);
        }
    }
}
