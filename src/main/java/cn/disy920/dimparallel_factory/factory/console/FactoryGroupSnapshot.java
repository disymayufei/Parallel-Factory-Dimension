package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.factory.FactoryService;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

public record FactoryGroupSnapshot(String dimension, String group, List<String> names, Map<String, Boolean> rules,
                                  List<Member> members) implements CustomPacketPayload {
    public record Member(UUID id, String label) {}
    public static final Type<FactoryGroupSnapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "factory_groups"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FactoryGroupSnapshot> CODEC = StreamCodec.ofMember(
        FactoryGroupSnapshot::write, FactoryGroupSnapshot::read);

    public static FactoryGroupSnapshot create(FactoryService service, String dimension, ServerPlayer manager, String name) {
        return create(service, dimension, new FactoryViewer(manager, null), name);
    }

    static FactoryGroupSnapshot create(FactoryService service, String dimension, FactoryViewer manager, String name) {
        if (name.isEmpty()) {
            return new FactoryGroupSnapshot(dimension, "", service.groups(dimension, manager.manager(dimension)).stream().sorted().toList(), Map.of(), List.of());
        }
        var group = service.groupView(dimension, manager.manager(dimension), name);
        var players = manager.player().serverLevel().getServer().getPlayerList();
        var members = group.players().stream().map(id -> {
            var online = players.getPlayer(id);
            return new Member(id, online == null ? id.toString() : online.getGameProfile().getName());
        }).sorted(java.util.Comparator.comparing(Member::label)).toList();
        return new FactoryGroupSnapshot(dimension, name, List.of(), group.rules(), members);
    }

    @Override
    public Type<FactoryGroupSnapshot> type() { return TYPE; }

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeUtf(dimension);
        buf.writeUtf(group, 32);
        buf.writeCollection(names, (b, n) -> b.writeUtf(n, 32));
        buf.writeMap(rules, (b, n) -> b.writeUtf(n, 64), (b, v) -> b.writeBoolean(v));
        buf.writeCollection(members, (b, m) -> { b.writeUUID(m.id()); b.writeUtf(m.label(), 36); });
    }

    private static FactoryGroupSnapshot read(RegistryFriendlyByteBuf buf) {
        return new FactoryGroupSnapshot(buf.readUtf(), buf.readUtf(32), buf.readList(b -> b.readUtf(32)),
            buf.readMap(b -> b.readUtf(64), b -> b.readBoolean()), buf.readList(b -> new Member(b.readUUID(), b.readUtf(36))));
    }
}
