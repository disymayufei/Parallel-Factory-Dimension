package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.performance.FactoryTickMonitor;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

public record LoadedFactorySnapshot(List<Entry> entries) implements CustomPacketPayload {
    public record Entry(String dimension, String name, double msPerTick, int players) {}
    public static final Type<LoadedFactorySnapshot> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "loaded_factories"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LoadedFactorySnapshot> CODEC = StreamCodec.of(
        (buf, snapshot) -> buf.writeCollection(snapshot.entries, (b, entry) -> {
            b.writeUtf(entry.dimension); b.writeUtf(entry.name); b.writeDouble(entry.msPerTick); b.writeVarInt(entry.players);
        }), buf -> new LoadedFactorySnapshot(buf.readList(b -> new Entry(b.readUtf(), b.readUtf(), b.readDouble(), b.readVarInt()))));
    @Override
    public Type<LoadedFactorySnapshot> type() { return TYPE; }

    static void send(ServerPlayer viewer, String expanded) {
        if (!NetworkRegistry.hasChannel(viewer.connection, TYPE.id())) {
            return;
        }
        var server = viewer.serverLevel().getServer();
        var factories = FactoryRuntime.require(server);
        var loader = FactoryRuntime.loader(server);
        var entries = new ArrayList<Entry>();
        FactoryChunkCount detail = null;
        for (var level : server.getAllLevels()) {
            if (!(level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator) || loader.isClosing(level.dimension())) {
                continue;
            }
            String id = level.dimension().location().toString();
            var owner = factories.ownerOf(id);
            if (owner.isEmpty()) {
                continue;
            }
            String name = PublicFactory.ID.equals(id) ? PublicFactory.NAME : FactoryDisplayName.playerName(server, owner.get()) + "的" + FactoryDisplayName.suffixOrDefault(factories.suffix(id));
            double ms = FactoryTickMonitor.snapshot(level).map(sample -> sample.averageNanos() / 1_000_000d).orElse(-1d);
            entries.add(new Entry(id, name, ms, level.players().size()));
            if (id.equals(expanded) && NetworkRegistry.hasChannel(viewer.connection, FactoryChunkCount.TYPE.id())) {
                detail = new FactoryChunkCount(id, FactoryConsole.forced(level));
            }
        }
        PacketDistributor.sendToPlayer(viewer, new LoadedFactorySnapshot(entries));
        if (detail != null) {
            PacketDistributor.sendToPlayer(viewer, detail);
        }
    }
}
