package cn.disy920.dimparallel_factory.factory.console;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record AdminReply(UUID subject, CustomPacketPayload data) implements CustomPacketPayload {
    public static final Type<AdminReply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "admin_player_view"));
    public static final StreamCodec<RegistryFriendlyByteBuf, AdminReply> CODEC = StreamCodec.of((b, reply) -> {
        b.writeUUID(reply.subject);
        switch (reply.data) {
            case ConsoleSnapshot s -> { b.writeByte(0); ConsoleSnapshot.CODEC.encode(b, s); }
            case FactoryInbox s -> { b.writeByte(1); FactoryInbox.CODEC.encode(b, s); }
            case FactoryGuiSnapshot s -> { b.writeByte(2); FactoryGuiSnapshot.CODEC.encode(b, s); }
            case FactoryGroupSnapshot s -> { b.writeByte(3); FactoryGroupSnapshot.CODEC.encode(b, s); }
            default -> throw new IllegalArgumentException("Unknown factory view");
        }
    }, b -> new AdminReply(b.readUUID(), switch (b.readByte()) {
        case 0 -> ConsoleSnapshot.CODEC.decode(b);
        case 1 -> FactoryInbox.CODEC.decode(b);
        case 2 -> FactoryGuiSnapshot.CODEC.decode(b);
        case 3 -> FactoryGroupSnapshot.CODEC.decode(b);
        default -> throw new IllegalArgumentException("Unknown factory view");
    }));
    @Override
    public Type<AdminReply> type() { return TYPE; }
}
