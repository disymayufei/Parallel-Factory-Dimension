package cn.disy920.dimparallel_factory.factory.travel;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

public record GearTripStatus(UUID trip, Phase phase) implements CustomPacketPayload {
    public enum Phase { STARTED, SUCCEEDED, FAILED }
    public static final Type<GearTripStatus> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "gear_trip"));
    public static final StreamCodec<RegistryFriendlyByteBuf, GearTripStatus> CODEC = StreamCodec.of(
        (buf, status) -> { buf.writeUUID(status.trip); buf.writeEnum(status.phase); },
        buf -> new GearTripStatus(buf.readUUID(), buf.readEnum(Phase.class)));

    @Override
    public Type<GearTripStatus> type() { return TYPE; }

    void send(ServerPlayer player) {
        if (player.connection.isAcceptingMessages() && NetworkRegistry.hasChannel(player.connection, TYPE.id())) {
            PacketDistributor.sendToPlayer(player, this);
        }
    }
}
