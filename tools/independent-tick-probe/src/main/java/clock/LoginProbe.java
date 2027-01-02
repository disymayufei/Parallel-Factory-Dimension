package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.core.FactoryPlayers;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.travel.FactoryTravel;
import com.mojang.authlib.GameProfile;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.UnconfiguredPipelineHandler;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.payload.ModdedNetworkQueryPayload;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.network.registration.PayloadRegistration;

/** Run the real player-list load, admission, removal and save hooks with in-process packet delivery. */
final class LoginProbe {
    private static final GameProfile profile = new GameProfile(new UUID(0x1234567L, 0xabc126L), "ClockLogin");
    private static final BlockPos home = new BlockPos(6, 142, 3);
    private static final boolean respawn = mode.startsWith("managed-respawn");
    private static final boolean independent = mode.endsWith("-independent");
    private static int busyHandoffs;
    private static BlockPos bed;
    private static int died;
    private static final AtomicInteger background = new AtomicInteger(), attended = new AtomicInteger();
    private static final AtomicBoolean updating = new AtomicBoolean();
    private static volatile boolean active;
    private static ServerPlayer user;
    private static Wire wire;
    private static EmbeddedChannel channel;
    private static int stage, lastChange, emptyAt, logins, removals;
    private static BlockPos saved;
    private static String factory;

    static class Wire extends Connection {
        int position = -1;
        boolean logged;
        Wire() {
            super(PacketFlow.SERVERBOUND);
        }

        @Override public void send(Packet<?> packet, PacketSendListener callback, boolean flush) {
            if (packet instanceof ClientboundPlayerPositionPacket pos) {
                position = pos.getId();
            } else if (packet instanceof ClientboundLoginPacket) {
                logged = true;
            }
            if (callback != null) {
                callback.onSuccess();
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static ModdedNetworkQueryPayload localChannels() throws ReflectiveOperationException {
        // Mirror exactly the test server's declared channels. A dedicated JVM cannot load
        // the client-only signatures on ClientConfigurationPacketListener.
        var field = NetworkRegistry.class.getDeclaredField("PAYLOAD_REGISTRATIONS");
        field.setAccessible(true);
        return ModdedNetworkQueryPayload.fromRegistry(
            (Map<ConnectionProtocol, Map<ResourceLocation, PayloadRegistration<?>>>)field.get(null));
    }

    static EmbeddedChannel open(MinecraftServer server, GameProfile profile, Wire wire) throws ReflectiveOperationException {
        var localChannel = new EmbeddedChannel(new ChannelInitializer<Channel>() {
            @Override protected void initChannel(Channel local) {
                var pipeline = local.pipeline();
                Connection.configureInMemoryPipeline(pipeline, PacketFlow.SERVERBOUND);
                // The test starts just before entering play, after the handshake decoder is done.
                pipeline.replace("decoder", "inbound_config", new UnconfiguredPipelineHandler.Inbound());
                wire.configurePacketHandler(pipeline);
            }
        });
        var info = ClientInformation.createDefault();
        var cookie = new CommonListenerCookie(profile, 0, info, false, ConnectionType.NEOFORGE);
        NetworkRegistry.initializeNeoForgeConnection(new ServerConfigurationPacketListenerImpl(server, wire, cookie),
            localChannels().queries());
        var user = new ServerPlayer(server, server.overworld(), profile, info);
        server.getPlayerList().placeNewPlayer(wire, user, cookie);
        check(wire.logged && user.connection == wire.getPacketListener(), "missing login packet or listener");
        check(server.getPlayerList().getPlayer(profile.getId()) == user && user.serverLevel().players().contains(user),
            "player not admitted");
        return localChannel;
    }

    private static void login(MinecraftServer server) throws ReflectiveOperationException {
        wire = new Wire();
        channel = open(server, profile, wire);
        user = server.getPlayerList().getPlayer(profile.getId());
        acknowledge();
        logins++;
        log("LOGIN admitted=" + logins + " level=" + user.serverLevel().dimension().location()
            + " at=" + user.blockPosition().toShortString());
    }

    private static void acknowledge() {
        check(wire.position >= 0, "position acknowledgement missing");
        user.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(wire.position));
        wire.position = -1;
        check(!user.isChangingDimension(), "teleport not acknowledged");
    }

    private static void logout(MinecraftServer server) {
        server.getPlayerList().remove(user);
        check(server.getPlayerList().getPlayer(profile.getId()) == null && !user.serverLevel().players().contains(user),
            "stale player after logout");
        channel.finishAndReleaseAll();
        user = null;
        removals++;
        lastChange = ticks;
        emptyAt = background.get();
    }

    static void before(Object world) {
        if (world != slow || !active) {
            return;
        }
        check(updating.compareAndSet(false, true), "two ticking threads");
        if (!slow.players().isEmpty()) {
            check(IndependentFactories.independentWorker() == independent, "unexpected occupied scheduler");
            attended.incrementAndGet();
        } else if (IndependentFactories.independentWorker()) {
            background.incrementAndGet();
        }
        if (IndependentFactories.independentWorker()) {
            long deadline = System.nanoTime() + 85 * MS, remaining;
            while ((remaining = deadline - System.nanoTime()) > 0) {
                LockSupport.parkNanos(remaining);
            }
        }
    }

    static void after(Object world) {
        if (world == slow) {
            updating.set(false);
        }
    }

    private static void checkInventory() {
        var stack = user.getInventory().getItem(3);
        check(stack.is(Items.DIAMOND) && stack.getCount() == 7 && user.getInventory().countItem(Items.DIAMOND) == 7,
            "inventory did not survive relog");
    }

    private static void respawnTick(MinecraftServer server) throws Exception {
        int age = ticks - lastChange;
        if (stage == 0 && age == 5) {
            IndependentFactories.acquire(slow);
            bed = user.blockPosition().east(2);
            var base = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.EAST);
            slow.setBlock(bed.west(), base.setValue(BedBlock.PART, BedPart.FOOT), 2);
            slow.setBlock(bed, base.setValue(BedBlock.PART, BedPart.HEAD), 2);
            var hit = new BlockHitResult(Vec3.atCenterOf(bed), Direction.UP, bed, false);
            user.connection.handleUseItemOn(new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, hit, 1));
            check(bed.equals(user.getRespawnPosition()) && slow.dimension().equals(user.getRespawnDimension()),
                "interacting with the bed did not set the spawn");
        }
        if (age == 10) {
            if (updating.get()) {
                busyHandoffs++;
            }
            check(FactoryTravel.leave(user) == 1, "leave before respawn");
            check(!updating.get() && !FactoryPlayers.handlesConnection(user.connection), "old session after exit");
            acknowledge();
            check(user.serverLevel() == server.overworld() && slow.players().isEmpty(), "factory not empty");
            if (stage == 1) {
                FactoryRuntime.require(server).revoke(factory, actor, profile.getId());
            }
        }
        if (age == 15) {
            user.kill();
            check(user.isDeadOrDying(), "death not observed");
            died = ticks;
        }
        if (age < 36 || ticks - died < 21 || !updating.get()) {
            return;
        }
        var old = user;
        var listener = old.connection;
        listener.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        user = listener.player;
        check(old != user && user.isAlive() && server.getPlayerList().getPlayer(profile.getId()) == user,
            "player list replacement");
        check(old.serverLevel().players().stream().noneMatch(p -> p == old) && user.serverLevel().players().contains(user),
            "old entity remained in level");
        acknowledge();
        log("RESPAWN stage=" + stage + " world=" + user.serverLevel().dimension().location()
            + " pos=" + user.blockPosition().toShortString());
        if (stage == 0) {
            check(user.serverLevel() == slow && !updating.get() && !IndependentFactories.busy(slow)
                && user.blockPosition().distSqr(bed) <= 5, "bed landing or concurrent tick");
            stage = 1;
            lastChange = ticks;
            return;
        }
        check(user.serverLevel() == server.overworld(), "revoked guest allowed to respawn in factory");
        logout(server);
        IndependentFactories.acquire(slow);
        active = false;
        check(slow.players().isEmpty() && (independent ? attended.get() > 0 && busyHandoffs > 0 : attended.get() == 20),
            "occupied respawn ticks");
        log("RESPAWN PASS bed=true revokedOverworld=true replacements=2 attended=" + attended
            + " background=" + background + " busyHandoffs=" + busyHandoffs);
        log("DONE");
        server.halt(false);
    }

    static void tick(MinecraftServer server) throws Exception {
        check(ticks < 400, "login timeout");
        if (ticks == 8) {
            check(FactoryPlayers.enabled() == independent, "invalid player configuration");
            var main = server.overworld();
            main.getChunkAt(home);
            main.setBlockAndUpdate(home.below(), Blocks.STONE.defaultBlockState());
            main.setBlockAndUpdate(home, Blocks.AIR.defaultBlockState());
            main.setBlockAndUpdate(home.above(), Blocks.AIR.defaultBlockState());
            var service = FactoryRuntime.require(server);
            factory = service.ensureOwned(actor);
            service.invite(factory, actor, profile.getId());
            service.accept(factory, profile.getId());
            slow = load(server, factory);
            active = true;
            return;
        }
        if (ticks < 60) {
            return;
        }
        if (respawn && user != null) {
            respawnTick(server);
            return;
        }
        if (user == null) {
            if (ticks - lastChange < 12 || background.get() <= emptyAt + 1 || !updating.get()) {
                return;
            }
            login(server);
            if (stage == 0) {
                check(user.serverLevel() == server.overworld(), "unexpected new-player location");
                user.connection.teleport(home.getX() + .5, home.getY(), home.getZ() + .5, 0, 0);
                acknowledge();
                if (!respawn) {
                    user.getInventory().setItem(3, new ItemStack(Items.DIAMOND, 7));
                }
                check(FactoryTravel.enter(user, slow.dimension().location()) == 1, "first entry");
                acknowledge();
            } else if (stage == 1) {
                check(user.blockPosition().equals(saved), "failed to restore position");
            } else {
                check(user.serverLevel() == server.overworld() && user.blockPosition().equals(home),
                    "revoked guest not returned to overworld");
                checkInventory();
                logout(server);
                IndependentFactories.acquire(slow);
                active = false;
                check(slow.players().isEmpty() && (independent ? attended.get() > 0 && busyHandoffs > 0 : attended.get() == 24),
                    "inconsistent player list");
                log("LOGIN PASS logins=" + logins + " logouts=" + removals + " attended=" + attended
                    + " background=" + background + " diamonds=7 revokedHome=true busyHandoffs=" + busyHandoffs);
                log("DONE");
                server.halt(false);
                return;
            }
            check(user.serverLevel() == slow && !updating.get() && !IndependentFactories.busy(slow)
                && !server.overworld().players().contains(user), "world not acquired on login");
            if (!respawn) {
                checkInventory();
                saved = user.blockPosition();
            }
            lastChange = ticks;
            return;
        }
        if (ticks - lastChange >= 12 && (!independent || updating.get())) {
            if (updating.get()) {
                busyHandoffs++;
            }
            var listener = user.connection;
            logout(server);
            check(!updating.get() && !FactoryPlayers.handlesConnection(listener), "old session after logout");
            stage++;
            if (stage == 2) {
                FactoryRuntime.require(server).revoke(factory, actor, profile.getId());
            }
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message + " at " + ticks + " stage " + stage);
        }
    }
}
