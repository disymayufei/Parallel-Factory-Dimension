package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;

import java.util.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.UsernameCache;
import net.neoforged.neoforge.network.PacketDistributor;

public record FactoryPlayerSearch(String query, List<Person> matches) implements CustomPacketPayload {
    public record Person(UUID id, String name, boolean online) {}
    public static final Type<FactoryPlayerSearch> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "factory_player_search"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FactoryPlayerSearch> CODEC = StreamCodec.of((b, s) -> {
        b.writeUtf(s.query, 64);
        b.writeCollection(s.matches, (buf, p) -> { buf.writeUUID(p.id); buf.writeUtf(p.name); buf.writeBoolean(p.online); });
    }, b -> new FactoryPlayerSearch(b.readUtf(64), b.readList(buf -> new Person(buf.readUUID(), buf.readUtf(), buf.readBoolean()))));
    @Override
    public Type<FactoryPlayerSearch> type() { return TYPE; }

    static boolean known(MinecraftServer server, UUID id) {
        if (PublicFactory.OWNER.equals(id)) {
            return false;
        }
        return server.getPlayerList().getPlayer(id) != null || UsernameCache.getLastKnownUsername(id) != null
            || FactoryRuntime.require(server).ownedBy(id).isPresent()
            || server.getProfileCache() != null && server.getProfileCache().get(id).isPresent();
    }

    static Map<UUID,String> knownNames(MinecraftServer server) {
        var names = new HashMap<>(UsernameCache.getMap());
        var service = FactoryRuntime.require(server);
        for (var id : service.dimensions()) service.ownerOf(id).ifPresent(owner ->
            names.computeIfAbsent(owner, uuid -> FactoryDisplayName.playerName(server, uuid)));
        server.getPlayerList().getPlayers().forEach(p -> names.put(p.getUUID(), p.getGameProfile().getName()));
        names.remove(PublicFactory.OWNER);
        return names;
    }

    static void search(ServerPlayer viewer, String query) {
        if (!CreativeConsoleSnapshot.canUse(viewer) || query.isBlank() || query.length() > 64) {
            return;
        }
        var server = viewer.serverLevel().getServer();
        String q = query.strip().toLowerCase(Locale.ROOT);
        var names = knownNames(server);
        try {
            UUID id = UUID.fromString(q);
            if (known(server, id)) {
                names.putIfAbsent(id, FactoryDisplayName.playerName(server, id));
            }
        } catch (IllegalArgumentException ignored) {}
        var rows = names.entrySet().stream()
            .filter(e -> e.getValue().toLowerCase(Locale.ROOT).contains(q) || e.getKey().toString().startsWith(q))
            .map(e -> new Person(e.getKey(), e.getValue(), server.getPlayerList().getPlayer(e.getKey()) != null))
            .sorted(Comparator.<Person,Boolean>comparing(p -> !p.name.equalsIgnoreCase(q))
                .thenComparing(p -> !p.name.toLowerCase(Locale.ROOT).startsWith(q))
                .thenComparing(Person::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Person::id))
            .limit(32).toList();
        PacketDistributor.sendToPlayer(viewer, new FactoryPlayerSearch(query, rows));
    }
}
