package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import com.mojang.authlib.GameProfile;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** An unrelated command or a periodic scan must not iterate a worker's live sublevels. */
public final class PhysicsAccessProbe {
    private static ServerLevel factory;
    private static Object observed;
    private static volatile boolean held;
    private static int reads, early, failures;
    private static boolean staff;
    private static UUID dragging;
    private static int globalReads;

    public static void staffRead(ServerLevel level) {
        if (staff && level == factory) {
            read(observed);
        }
    }

    public static void playerRead(UUID id) {
        if (dragging != null && dragging.equals(id) && DimensionTickCoordinator.isParallelThread()) {
            globalReads++;
        }
    }

    public static void read(Object container) {
        if (container != null && container == observed && Thread.currentThread() == factory.getServer().getRunningThread()) {
            reads++;
            if (held) {
                early++;
            }
        }
    }

    @FunctionalInterface
    interface Query {
        void run() throws Exception;
    }

    static void checkQuery(String name, Query query) throws Exception {
        boolean periodic = name.equals("collision") || name.equals("active") || name.equals("drive");
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        staff = name.equals("staff") || name.equals("static");
        observed = SubLevelContainer.getContainer(factory);
        reads = early = 0;
        var worker = DimensionTickCoordinator.submitIdleLevel(factory, () -> {
            held = true;
            started.countDown();
            try {
                release.await(periodic ? 1500 : 200, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            } finally {
                held = false;
            }
            return null;
        });
        try {
            if (!started.await(4, TimeUnit.SECONDS) || !held || !IndependentFactories.busy(factory)) {
                throw new AssertionError("missing busy world " + name);
            }
            query.run();
            if (periodic) {
                boolean deferred = held && reads == 0;
                log("PHYSICS SCAN name=" + name + " deferred=" + deferred);
                if (!deferred) {
                    failures++;
                }
                release.countDown();
                IndependentFactories.await(worker);
                IndependentFactories.acquire(factory);
                query.run();
            }
        } finally {
            release.countDown();
            IndependentFactories.await(worker);
            IndependentFactories.acquire(factory);
            observed = null;
            staff = false;
        }
        log("PHYSICS ACCESS name=" + name + " reads=" + reads + " early=" + early);
        if (reads == 0 || early != 0) {
            failures++;
        }
    }

    @SuppressWarnings("unchecked")
    private static void checkToolgun(MinecraftServer server) throws Exception {
        var manager = Class.forName("com.enxv.aeronauticsstructuretool.server.SubLevelCollisionToggleManager");
        var scan = manager.getMethod("onServerTickPost", ServerTickEvent.Post.class);
        var scanner = manager.getConstructor().newInstance();
        var event = new ServerTickEvent.Post(() -> true, server);
        checkQuery("collision", () -> scan.invoke(scanner, event));

        var ship = (ServerSubLevel)SubLevelContainer.getContainer(factory).getAllSubLevels().getFirst();
        var toggle = manager.getMethod("toggle", ServerLevel.class, ServerSubLevel.class);
        var states = manager.getDeclaredField("activeStates");
        states.setAccessible(true);
        var active = (java.util.Map<UUID, Object>)states.get(scanner);
        if (!(Boolean)toggle.invoke(scanner, factory, ship)) {
            throw new AssertionError("collision not disabled");
        }
        // An unrelated stale entry still has to be removed during the busy tick.
        var removed = new UUID(17, 199);
        var constructor = active.get(ship.getUniqueId()).getClass().getDeclaredConstructor(ServerLevel.class, UUID.class);
        constructor.setAccessible(true);
        active.put(removed, constructor.newInstance(server.overworld(), removed));
        checkQuery("active", () -> {
            scan.invoke(scanner, event);
            if (active.containsKey(removed) || !active.containsKey(ship.getUniqueId())) {
                throw new AssertionError("lost active state or retained stale collision");
            }
        });
        if ((Boolean)toggle.invoke(scanner, factory, ship) || !active.isEmpty()) {
            throw new AssertionError("collision not restored");
        }
        log("PHYSICS SCAN restored=true");
    }

    private static final class StaffWire extends LoginProbe.Wire {
        final CountDownLatch sent = new CountDownLatch(1), resume = new CountDownLatch(1);
        int deliveries, onWorker;

        @Override
        public void send(Packet<?> packet, PacketSendListener callback, boolean flush) {
            if (packet instanceof ClientboundCustomPayloadPacket custom) {
                MachineProbe.captureHandle(custom.payload());
            }
            if (dragging != null && packet instanceof ClientboundCustomPayloadPacket custom
                    && custom.payload().getClass().getSimpleName().equals("PhysicsStaffDragSessionsPacket")) {
                deliveries++;
                if (DimensionTickCoordinator.isParallelThread()) {
                    onWorker++;
                    sent.countDown();
                    try {
                        if (!resume.await(5, TimeUnit.SECONDS)) {
                            throw new AssertionError("staff broadcast blocked");
                        }
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(interrupted);
                    }
                }
            }
            super.send(packet, callback, flush);
        }
    }

    private static void checkStaff(MinecraftServer server) throws Exception {
        var handler = Class.forName("dev.simulated_team.simulated.content.physics_staff.PhysicsStaffServerHandler");
        var sync = handler.getMethod("sendAllData", Player.class);
        var profile = new GameProfile(new UUID(17, 78), "ClockStaff");
        var wire = new StaffWire();
        var channel = LoginProbe.open(server, profile, wire);
        var second = new GameProfile(new UUID(17, 79), "ClockWitness");
        var last = new GameProfile(new UUID(17, 80), "ClockDepart");
        var witness = LoginProbe.open(server, second, new LoginProbe.Wire());
        var departing = LoginProbe.open(server, last, new LoginProbe.Wire());
        var player = server.getPlayerList().getPlayer(profile.getId());
        try {
            checkQuery("staff", () -> sync.invoke(null, player));
            // An old drag for a player now in another world must end locally.
            var state = handler.getMethod("get", ServerLevel.class).invoke(null, factory);
            var drag = handler.getMethod("drag", UUID.class, UUID.class, Vector3dc.class, Vector3dc.class, Quaterniondc.class);
            var tick = handler.getMethod("tick");
            var sessions = handler.getDeclaredField("draggingSessions");
            sessions.setAccessible(true);
            var ship = (ServerSubLevel)SubLevelContainer.getContainer(factory).getAllSubLevels().getFirst();
            AddonWorldProbe.checkRequests(factory, player, ship);
            MachineProbe.check(factory, player, ship);
            dragging = player.getUUID();
            var anchor = new Vector3d(4, 5, 6);
            drag.invoke(state, dragging, ship.getUniqueId(), new Vector3d(), anchor, new Quaterniond());
            var snapshot = handler.getDeclaredMethod("makeSessionsPacket", ServerLevel.class, handler);
            snapshot.setAccessible(true);
            var packet = snapshot.invoke(null, factory, state);
            var entries = (java.util.List<?>)packet.getClass().getMethod("sessions").invoke(packet);
            Object pair = entries.getFirst();
            Object position = pair.getClass().getMethod("getSecond").invoke(pair);
            drag.invoke(state, dragging, ship.getUniqueId(), new Vector3d(), new Vector3d(7, 8, 9), new Quaterniond());
            log("PHYSICS DRAG snapshot=" + anchor.equals(position));
            if (!anchor.equals(position)) {
                failures++;
            }
            var active = (java.util.Map<?, ?>)sessions.get(state);
            if (!active.containsKey(dragging)) {
                throw new AssertionError("staff drag missing");
            }
            var worker = DimensionTickCoordinator.submitIdleLevel(factory, () -> {
                try {
                    tick.invoke(state);
                } catch (ReflectiveOperationException ex) {
                    throw new AssertionError(ex);
                }
                return !active.containsKey(dragging);
            });
            // While the old broadcast iterator points at the first player, disconnect the last.
            // With ownership handoff, the worker instead finishes before any server sends.
            worker.whenComplete((result, error) -> wire.sent.countDown());
            try {
                if (!wire.sent.await(5, TimeUnit.SECONDS)) {
                    throw new AssertionError("worker failed to post staff packet");
                }
                server.getPlayerList().remove(server.getPlayerList().getPlayer(last.getId()));
            } finally {
                wire.resume.countDown();
            }
            boolean revoked = IndependentFactories.await(worker);
            IndependentFactories.acquire(factory);
            DimensionTickCoordinator.drainPortals();
            log("PHYSICS DRAG revoked=" + revoked + " globalReads=" + globalReads);
            log("PHYSICS DRAG delivered=" + wire.deliveries + " onWorker=" + wire.onWorker);
            if (!revoked || globalReads != 0 || wire.deliveries != 1 || wire.onWorker != 0) {
                failures++;
            }
        } finally {
            dragging = null;
            server.getPlayerList().remove(player);
            server.getPlayerList().remove(server.getPlayerList().getPlayer(second.getId()));
            var remaining = server.getPlayerList().getPlayer(last.getId());
            if (remaining != null) {
                server.getPlayerList().remove(remaining);
            }
            departing.finishAndReleaseAll();
            witness.finishAndReleaseAll();
            channel.finishAndReleaseAll();
        }
    }

    static void tick(MinecraftServer server) throws Exception {
        if (ticks == 8) {
            factory = load(server, FactoryRuntime.require(server).ensureOwned(new UUID(17, 1)));
        }
        if (ticks != 90) {
            return;
        }
        IndependentFactories.acquire(factory);
        FactoryPhysics.assemble(server, factory);
        var body = (ServerSubLevel)SubLevelContainer.getContainer(factory).getAllSubLevels().getFirst();
        var saved = dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer.toData(body, java.util.List.of());
        var bounds = saved.bounds();
        if (bounds.minX() != 7 || bounds.minY() != 86 || bounds.minZ() != 7
                || bounds.maxX() != 8 || bounds.maxY() != 87 || bounds.maxZ() != 8) {
            throw new AssertionError("wrong storage bounds before first local tick");
        }
        log("PHYSICS BOUNDS immediate=true unitCube=true");
        checkToolgun(server);
        String prefix = "dev.rew1nd.sableschematicapi.sublevel.";
        var directory = Class.forName(prefix + "SubLevelDirectoryService").getMethod("list", ServerLevel.class);
        var groups = Class.forName(prefix + "SubLevelGroupService").getMethod("listAll", MinecraftServer.class);
        var flush = Class.forName(prefix + "SubLevelStorageFlushService").getMethod("flush", MinecraftServer.class);
        checkQuery("directory", () -> directory.invoke(null, factory));
        checkQuery("groups", () -> groups.invoke(null, server));
        checkQuery("flush", () -> flush.invoke(null, server));
        var recovery = Class.forName("net.sprocketgames.create_aeronautics_automated_logistics.service.ShipRecoveryService")
            .getMethod("knownStoredShipIds", MinecraftServer.class);
        checkQuery("recovery", () -> recovery.invoke(null, server));
        checkStaff(server);
        for (int kind = 0; kind < 3; kind++) {
            new RosterProbe().verify(factory, kind);
        }
        if (!AddonWorldProbe.checkRedirects(factory)) failures++;
        AddonWorldProbe.checkTables();
        if (failures != 0) {
            throw new AssertionError("unsafe or unexercised Sable accesses " + failures);
        }
        log("PHYSICS ACCESS PASS");
        log("DONE");
        server.halt(false);
    }
}
