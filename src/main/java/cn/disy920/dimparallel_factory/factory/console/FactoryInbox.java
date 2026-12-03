package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.factory.FactoryRuntime;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

public record FactoryInbox(List<Invitation> invitations) implements CustomPacketPayload {
    public record Invitation(String dimension, UUID sender, String senderName, String description) {}
    public static final Type<FactoryInbox> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "factory_inbox"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FactoryInbox> CODEC = StreamCodec.of(
        (buf, inbox) -> buf.writeCollection(inbox.invitations(), (b, i) -> {
            b.writeUtf(i.dimension()); b.writeUUID(i.sender()); b.writeUtf(i.senderName()); b.writeUtf(i.description());
        }),
        buf -> new FactoryInbox(buf.readList(b -> new Invitation(b.readUtf(), b.readUUID(), b.readUtf(), b.readUtf()))));
    @Override
    public Type<FactoryInbox> type() { return TYPE; }

    static void sync(ServerPlayer player) {
        if (player != null) {
            sync(new FactoryViewer(player, null));
        }
    }

    static void sync(FactoryViewer view) {
        var player = view.player();
        if (!NetworkRegistry.hasChannel(player.connection, TYPE.id())) {
            return;
        }
        var server = player.serverLevel().getServer();
        var service = FactoryRuntime.require(server);
        var pending = service.inviteSenders(view.subject()).entrySet().stream().sorted(Map.Entry.comparingByKey()).map(entry -> {
            String id = entry.getKey();
            UUID sender = entry.getValue(), owner = service.ownerOf(id).orElseThrow();
            String prefix = owner.equals(sender) ? "TA" : FactoryDisplayName.playerName(server, owner);
            String description = "邀请你加入" + prefix + "的" + FactoryDisplayName.suffixOrDefault(service.suffix(id));
            return new Invitation(id, sender, FactoryDisplayName.playerName(server, sender), description);
        }).toList();
        view.send(new FactoryInbox(pending));
    }
}
