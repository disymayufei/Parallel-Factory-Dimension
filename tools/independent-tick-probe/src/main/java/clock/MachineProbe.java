package clock;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.util.LevelAccelerator;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Use the real add-on entry points, including their live iterables, packet payloads and Post handlers. */
final class MachineProbe {
    private static final String AERO = "dev.eriksonn.aeronautics.content.blocks.";
    private static final String SIM = "dev.simulated_team.simulated.";
    private static final int THREADS = 8;
    private static Collection<?> handlePacket;

    private static Field field(Class<?> type, String name) throws Exception {
        var f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static BlockState state(String id) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).orElseThrow().defaultBlockState();
    }

    @FunctionalInterface
    interface Lane {
        int run(int index) throws Exception;
    }

    static int overlap(int threads, Lane lane) throws Exception {
        var ready = new CountDownLatch(threads);
        var tasks = new ArrayList<Future<Integer>>();
        try (var pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                int index = i;
                tasks.add(pool.submit(() -> {
                    ready.countDown();
                    if (!ready.await(5, TimeUnit.SECONDS)) throw new AssertionError("missing machine worker");
                    return lane.run(index);
                }));
            }
            int errors = 0;
            for (var task : tasks) errors += task.get(10, TimeUnit.SECONDS);
            return errors;
        }
    }

    private static int balloons(ServerLevel level) throws Exception {
        var type = Class.forName(AERO + "hot_air.balloon.ServerBalloon");
        var graph = Class.forName(AERO + "hot_air.balloon.graph.BalloonLayerGraph").getConstructor(int.class);
        var capacity = field(type.getSuperclass(), "capacity");
        var mean = field(type, "averagePosition");
        var added = type.getDeclaredMethod("onHotAirAdded", BlockPos.class);
        added.setAccessible(true);
        var instances = new Object[THREADS];
        for (int i = 0; i < THREADS; i++) {
            instances[i] = type.getConstructors()[0].newInstance(level, new LevelAccelerator(level), BlockPos.ZERO,
                graph.newInstance(0), new ObjectArrayList<>());
            capacity.setInt(instances[i], 1);
        }
        // At capacity one the centroid must be the added block's center. Every worker owns a
        // different balloon, including its origin, accumulator and gas graph.
        return overlap(THREADS, i -> {
            int wrong = 0;
            var pos = new BlockPos(10 + i, 70 + i, 30 - i);
            var expected = new Vector3d(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
            var current = (Vector3d)mean.get(instances[i]);
            for (int trial = 0; trial < 10000; trial++) {
                current.zero();
                added.invoke(instances[i], pos);
                if (!expected.equals(current)) wrong++;
            }
            return wrong;
        });
    }

    // Re-enter between a movement check and consumption of its returned Iterable.
    private static boolean stablePositions(ServerLevel level, Class<?> type, String name, BlockState state) throws Exception {
        var check = type.getDeclaredMethod(name, BlockState.class, Level.class, BlockPos.class, Set.class);
        check.setAccessible(true);
        var first = (List<?>)check.invoke(null, state, level, new BlockPos(7, 96, 7), Set.of());
        var expected = List.copyOf(first);
        if (expected.isEmpty()) throw new AssertionError("empty " + name);
        check.invoke(null, Blocks.AIR.defaultBlockState(), level, BlockPos.ZERO, Set.of());
        return expected.equals(first);
    }

    @SuppressWarnings("unchecked")
    private static boolean machines(ServerLevel level) throws Exception {
        var state = state("offroad:borehead_bearing");
        var offroad = stablePositions(level, state.getBlock().getClass(), "lambda$static$0", state);
        var simulated = stablePositions(level, Class.forName(SIM + "index.SimBlockMovementChecks"),
            "registerDefaultAdditionalBlocks", state("create:belt"));
        var bearing = ((EntityBlock)state.getBlock()).newBlockEntity(new BlockPos(6, 105, 6), state);
        bearing.setLevel(level);
        var type = bearing.getClass();
        field(type, "initialized").setBoolean(bearing, true);
        field(type, "accelerator").set(bearing, new LevelAccelerator(level));
        ((List<Vector3d>)field(type, "centerMiningPositions").get(bearing)).add(new Vector3d(6, 105, 6));
        type.getMethod("setSpeed", float.class).invoke(bearing, 16f);
        if (!(boolean)type.getMethod("isActive").invoke(bearing)) throw new AssertionError("inactive bearing");
        var box = field(type, "TEMP_BOUNDING_BOX_INT").get(null);
        var minY = box.getClass().getMethod("minY");
        var original = minY.invoke(box);
        type.getMethod("updateMiningBlocks").invoke(bearing);
        boolean bounds = original.equals(minY.invoke(box));

        var behaviour = Class.forName(AERO + "propeller.behaviour.PropellerActorBehaviour");
        var ctor = behaviour.getConstructors()[0];
        var port = ctor.getParameterTypes()[1];
        var propeller = Proxy.newProxyInstance(port.getClassLoader(), new Class<?>[] {port},
            (proxy, method, args) -> switch (method.getName()) {
                case "getBlockDirection" -> Direction.UP;
                case "getThrust", "getAirflow" -> 16d;
                default -> throw new AssertionError(method);
            });
        var actor = ctor.newInstance(bearing, propeller);
        behaviour.getMethod("addSimpleLayer", double.class, double.class).invoke(actor, 0d, 2d);
        behaviour.getMethod("setThrustDirection", Vector3dc.class).invoke(actor, new Vector3d(0, 1, 0));
        var thrust = (Vector3d)field(behaviour, "STORED_TRANSFORMED_THRUST").get(null);
        var initial = new Vector3d(thrust);
        behaviour.getMethod("pushEntities").invoke(actor);
        boolean isolated = initial.equals(thrust);
        ClockProbe.log("PHYSICS MACHINES offroad=" + offroad + " simulated=" + simulated
            + " bounds=" + bounds + " thrust=" + isolated);
        return offroad && simulated && bounds && isolated;
    }

    private static boolean projectors(ServerLevel level) throws Exception {
        var state = state("sable_schematic_api:projector");
        var projector = (EntityBlock)state.getBlock();
        var scheduler = Class.forName("dev.rew1nd.sableschematicapi.survival.projector.ProjectorTerrainScanScheduler");
        var active = (Set<?>)field(scheduler, "ACTIVE").get(null);
        if (!active.isEmpty()) throw new AssertionError("non-empty projector fixture");
        var instances = new ArrayList<Object>();
        for (int i = 0; i < 2048; i++) {
            var block = projector.newBlockEntity(new BlockPos(i, 107, 5), state);
            block.setLevel(level);
            instances.add(block);
        }
        var add = scheduler.getMethod("add", instances.getFirst().getClass());
        var post = scheduler.getMethod("tick", ServerTickEvent.Post.class);
        var event = new ServerTickEvent.Post(() -> true, level.getServer());
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        add.invoke(null, instances.getFirst());
        var worker = DimensionTickCoordinator.submitIdleLevel(level, () -> {
            started.countDown();
            try {
                return release.await(4, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new AssertionError(ex);
            }
        });
        boolean deferred;
        try {
            if (!started.await(4, TimeUnit.SECONDS)) throw new AssertionError("missing projector overlap");
            post.invoke(null, event);
            deferred = active.contains(instances.getFirst());
        } finally {
            release.countDown();
            if (!IndependentFactories.await(worker)) throw new AssertionError("projector blocked the server");
            IndependentFactories.acquire(level);
        }
        // An idle projector's scan returns zero and the scheduler removes it from the set.
        post.invoke(null, event);
        boolean drained = active.isEmpty();
        overlap(THREADS, i -> {
            for (int j = i; j < instances.size(); j += THREADS) add.invoke(null, instances.get(j));
            return 0;
        });
        int count = active.size();
        long found = instances.stream().filter(active::contains).count();
        scheduler.getMethod("clear").invoke(null);
        ClockProbe.log("PHYSICS PROJECTORS deferred=" + deferred + " drained=" + drained
            + " count=" + count + " found=" + found);
        return deferred && drained && count == instances.size() && found == instances.size();
    }

    @SuppressWarnings("unchecked")
    private static void reveals(ServerLevel level, ServerPlayer player) throws Exception {
        // A player entering another world must be skipped while the worker ends and starts reveals.
        if (level == player.level()) throw new AssertionError("expected an unrelated player");
        var groups = Class.forName("dev.rew1nd.sableschematicapi.survival.projector.ProjectorRevealGroups");
        var active = (Map<UUID, Object>)field(groups, "ACTIVE").get(null);
        if (!active.isEmpty()) throw new AssertionError("non-empty reveal fixture");
        var make = Class.forName(groups.getName() + "$Active").getDeclaredConstructors()[0];
        make.setAccessible(true);
        var sync = groups.getDeclaredMethod("sync", ServerPlayer.class);
        sync.setAccessible(true);
        for (int i = 0; i < 64; i++) {
            var id = new UUID(19, i);
            active.put(id, make.newInstance(id, level, null, BlockPos.ZERO, new Vector3d(0, 1, 0),
                0d, 1d, 0L, Long.MAX_VALUE));
        }
        var key = new UUID(19, 64);
        var entry = active.values().iterator().next();
        var started = new CountDownLatch(1);
        var stop = new AtomicBoolean();
        var worker = DimensionTickCoordinator.submitIdleLevel(level, () -> {
            int changes = 0;
            long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            do {
                active.put(key, entry);
                active.remove(key);
                changes++;
                started.countDown();
            } while (!stop.get() && System.nanoTime() < limit);
            return changes;
        });
        int changes;
        try {
            if (!started.await(4, TimeUnit.SECONDS)) throw new AssertionError("missing reveal overlap");
            for (int i = 0; i < 1024; i++) sync.invoke(null, player);
            if (worker.isDone()) throw new AssertionError("reveal sync blocked");
        } finally {
            stop.set(true);
            changes = IndependentFactories.await(worker);
            IndependentFactories.acquire(level);
            active.clear();
        }
        if (changes == 0) throw new AssertionError("no concurrent reveal edits");
        ClockProbe.log("PHYSICS REVEALS reads=1024 changes=" + changes);
    }

    static void captureHandle(Object payload) {
        if (payload.getClass().getSimpleName().equals("ClientboundPlayersHoldingHandlePacket")) {
            try {
                handlePacket = (Collection<?>)payload.getClass().getMethod("uuids").invoke(payload);
            } catch (ReflectiveOperationException ex) {
                throw new AssertionError(ex);
            }
        }
    }

    private static boolean handle(ServerPlayer player) throws Exception {
        var type = Class.forName(SIM + "content.blocks.handle.ServerHandleHoldingHandler");
        handlePacket = null;
        type.getMethod("startHolding", Player.class).invoke(null, player);
        var sent = handlePacket;
        if (sent == null || !sent.contains(player.getUUID())) throw new AssertionError("no handle packet");
        type.getMethod("stopHolding", Player.class).invoke(null, player);
        boolean stable = sent.contains(player.getUUID()) && !handlePacket.contains(player.getUUID());
        handlePacket = null;
        return stable;
    }

    private static void lodestones(ServerLevel level) throws Exception {
        var type = Class.forName(SIM + "content.navigation_targets.lodestone_compass_compatability.LodestoneTrackingMap");
        var table = type.getMethod("getOrLoad", Level.class).invoke(null, level);
        var register = type.getMethod("addOrGetLodestoneTrackingPoint", BlockPos.class);
        var scratch = (Vector3d)field(type, "DUMMY").get(null);
        var original = new Vector3d(scratch);
        var first = new BlockPos(6, 93, 4);
        var second = first.offset(5, 1, 1);
        var left = register.invoke(table, first);
        var right = register.invoke(table, second);
        if (left == null || right == null || left.equals(right) || !original.equals(scratch)
                || !left.equals(register.invoke(table, first)) || !right.equals(register.invoke(table, second))) {
            throw new AssertionError("shared lodestone scratch or unstable IDs");
        }
        ClockProbe.log("PHYSICS LODESTONES distinct=true stable=true");
    }

    private static boolean diagram(ServerLevel level, ServerPlayer player, ServerSubLevel ship) throws Exception {
        var type = Class.forName(SIM + "content.entities.diagram.DiagramEntity");
        var queue = type.getMethod("queueDiagramDataFor", SubLevel.class, ServerPlayer.class);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var handedBack = new AtomicBoolean();
        var worker = DimensionTickCoordinator.submitIdleLevel(level, () -> {
            started.countDown();
            try {
                release.await(200, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new AssertionError(ex);
            }
            handedBack.set(true);
            return null;
        });
        boolean safe;
        try {
            if (!started.await(4, TimeUnit.SECONDS) || handedBack.get()) throw new AssertionError("no diagram overlap");
            queue.invoke(null, ship, player);
            safe = handedBack.get();
        } finally {
            release.countDown();
            IndependentFactories.await(worker);
            IndependentFactories.acquire(level);
        }
        type.getMethod("postPhysicsTick", Level.class).invoke(null, level);
        return safe;
    }

    static void check(ServerLevel level, ServerPlayer player, ServerSubLevel ship) throws Exception {
        boolean projectors = projectors(level);
        int wrong = balloons(level);
        ClockProbe.log("PHYSICS BALLOONS trials=80000 errors=" + wrong);
        boolean machines = machines(level);
        boolean handles = handle(player);
        boolean diagrams = diagram(level, player, ship);
        ClockProbe.log("PHYSICS SIMULATED handles=" + handles + " diagrams=" + diagrams);
        reveals(level, player);
        lodestones(level);
        WorldIndexProbe.check(level.getServer());
        if (!machines || !handles || !diagrams || !projectors || wrong != 0) {
            throw new AssertionError("unsafe machine accesses");
        }
    }
}
