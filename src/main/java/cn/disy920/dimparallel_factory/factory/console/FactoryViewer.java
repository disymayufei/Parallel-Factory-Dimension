package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import java.util.UUID;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNull;

/** 记录接收控制台数据的玩家连接，以及当前被管理的玩家身份。 */
record FactoryViewer(@NotNull ServerPlayer player, @Nullable UUID delegated) {
    @NotNull UUID subject() { return delegated == null ? player.getUUID() : delegated; }

    UUID manager(String dimension) {
        if (PublicFactory.ID.equals(dimension) && delegated == null && player.hasPermissions(2)) {
            return PublicFactory.OWNER;
        }
        return subject();
    }

    void send(@NotNull CustomPacketPayload payload) {
        PacketDistributor.sendToPlayer(player, delegated == null ? payload : new AdminReply(delegated, payload));
    }
}
