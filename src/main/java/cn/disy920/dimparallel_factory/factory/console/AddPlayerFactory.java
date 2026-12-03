package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.factory.FactoryRuntime;

import java.io.IOException;
import java.nio.file.Files;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

public record AddPlayerFactory(UUID owner, int expectedCount) implements CustomPacketPayload {
    public static final Type<AddPlayerFactory> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "add_player_factory"));
    public static final StreamCodec<RegistryFriendlyByteBuf, AddPlayerFactory> CODEC = StreamCodec.of(
        (buf, request) -> { buf.writeUUID(request.owner); buf.writeVarInt(request.expectedCount); },
        buf -> new AddPlayerFactory(buf.readUUID(), buf.readVarInt()));
    @Override
    public Type<AddPlayerFactory> type() { return TYPE; }

    void handle(ServerPlayer actor) {
        if (!CreativeConsoleSnapshot.canUse(actor)) {
            return;
        }
        var server = actor.serverLevel().getServer();
        if (!FactoryPlayerSearch.known(server, owner)) {
            actor.sendSystemMessage(Component.literal("服务器没有这位玩家的记录"));
            return;
        }
        var service = FactoryRuntime.require(server);
        String feedback;
        try {
            var world = server.getWorldPath(LevelResource.ROOT);
            String id = service.addForPlayer(owner, expectedCount, candidate -> {
                ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(candidate));
                return server.levelKeys().contains(key) || Files.exists(DimensionType.getStorageFolder(key, world));
            });
            feedback = "已为" + FactoryDisplayName.playerName(server, owner) + "添加工厂维度 " + service.slot(id);
        } catch (IllegalStateException e) {
            feedback = e.getMessage();
        } catch (IOException e) {
            com.mojang.logging.LogUtils.getLogger().error("Could not save new factory for {}", owner, e);
            feedback = "存盘失败，未添加工厂维度";
        }
        FactoryConsole.send(new FactoryViewer(actor, owner), ConsoleSnapshot.Mode.UPDATE, "", feedback, 0);
    }
}
