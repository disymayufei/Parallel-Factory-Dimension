package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.DimParallelMod;
import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.jetbrains.annotations.Nullable;

public record CreativeConsoleSnapshot(boolean open, int factories, int occupiedSlots, int slotLimit) implements CustomPacketPayload {
    public static final Type<CreativeConsoleSnapshot> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "creative_console"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CreativeConsoleSnapshot> CODEC = StreamCodec.of(
        (b, s) -> {
            b.writeBoolean(s.open()); b.writeVarInt(s.factories()); b.writeVarInt(s.occupiedSlots()); b.writeVarInt(s.slotLimit());
        }, b -> new CreativeConsoleSnapshot(b.readBoolean(), b.readVarInt(), b.readVarInt(), b.readVarInt()));
    @Override
    public Type<CreativeConsoleSnapshot> type() { return TYPE; }

    public static boolean canUse(@Nullable ServerPlayer player) {
        return player != null && player.isAlive() && player.isCreative() && player.hasPermissions(2)
            && cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()
            && player.getMainHandItem().is(DimParallelMod.CREATIVE_SPACETIME_GEAR.get());
    }

    static boolean send(ServerPlayer player, boolean open, String expanded) {
        if (!canUse(player) || !NetworkRegistry.hasChannel(player.connection, TYPE.id())) {
            return false;
        }
        var server = player.serverLevel().getServer();
        PacketDistributor.sendToPlayer(player, new CreativeConsoleSnapshot(open, FactoryRuntime.require(server).dimensions().size(),
            FactoryRuntime.loader(server).loadedOrStarting(), DimParallelConfig.maxLoadedFactories));
        LoadedFactorySnapshot.send(player, expanded);
        return true;
    }
}
