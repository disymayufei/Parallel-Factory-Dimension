package clock;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Change the live roster between the first and second sends of a real PlayerList broadcast. */
final class RosterProbe {
    private final CountDownLatch first = new CountDownLatch(1), resume = new CountDownLatch(1);
    private final ClientboundSystemChatPacket marker = new ClientboundSystemChatPacket(Component.literal("clock:roster"), false);

    private final class Client extends LoginProbe.Wire {
        EmbeddedChannel channel;
        ServerPlayer player;
        int received;

        @Override
        public void send(Packet<?> packet, PacketSendListener callback, boolean flush) {
            if (packet == marker) {
                received++;
                first.countDown();
                try {
                    if (!resume.await(5, TimeUnit.SECONDS)) {
                        throw new AssertionError("broadcast blocked in disconnect");
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(ex);
                }
            }
            super.send(packet, callback, flush);
        }
    }

    void verify(ServerLevel factory, int kind) throws Exception {
        var server = factory.getServer();
        var list = server.getPlayerList();
        var clients = new Client[] {new Client(), new Client(), new Client()};
        try {
            for (int i = 0; i < clients.length; i++) {
                var profile = new GameProfile(new UUID(800 + kind, 10 + i), "Roster" + kind + i);
                clients[i].channel = LoginProbe.open(server, profile, clients[i]);
                clients[i].player = list.getPlayer(profile.getId());
            }
            // Removing an earlier element breaks indexed size/get loops. Removing the last
            // element forces a fail-fast iterator to validate modCount on its next access.
            var departing = clients[kind == 2 ? 0 : 2].player;
            var world = server.overworld().dimension();
            var worker = DimensionTickCoordinator.submitIdleLevel(factory, () -> {
                var before = list.getPlayers();
                if (before.size() != 3 || list.getPlayer(departing.getUUID()) != departing) {
                    throw new AssertionError("missing online player");
                }
                switch (kind) {
                    case 0 -> list.broadcastAll(marker);
                    case 1 -> list.broadcastAll(marker, world);
                    case 2 -> list.broadcast(null, 0, 0, 0, 1e7, world, marker);
                    default -> throw new AssertionError(kind);
                }
                return before.size() == 3 && list.getPlayers().size() == 2
                    && list.getPlayer(departing.getUUID()) == null
                    && list.getPlayerByName(departing.getGameProfile().getName()) == null
                    && list.getPlayerCount() == 2 && list.getPlayerNamesArray().length == 2;
            });
            worker.whenComplete((result, failure) -> first.countDown());
            try {
                if (!first.await(5, TimeUnit.SECONDS)) {
                    throw new AssertionError("missing broadcast");
                }
                list.remove(departing);
            } finally {
                resume.countDown();
            }
            boolean stable = IndependentFactories.await(worker);
            IndependentFactories.acquire(factory);
            for (var client : clients) {
                if (client.player != departing && client.received != 1) {
                    throw new AssertionError("lost or repeated broadcast " + kind + ": " + client.received);
                }
            }
            ClockProbe.log("PHYSICS ROSTER mode=" + kind + " stable=" + stable + " remaining=2");
            if (!stable) {
                throw new AssertionError("roster changed during a read or failed to refresh");
            }
        } finally {
            resume.countDown();
            IndependentFactories.acquire(factory);
            for (var client : clients) {
                if (client.player != null && list.getPlayer(client.player.getUUID()) == client.player) {
                    list.remove(client.player);
                }
                if (client.channel != null) {
                    client.channel.finishAndReleaseAll();
                }
            }
        }
    }
}
