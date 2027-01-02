package clock;

import static clock.PhysicsAccessProbe.checkQuery;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Exercise the real handlers without bundling optional add-ons on the probe classpath. */
final class AddonWorldProbe {
    private static final String CLEAN = "com.swigbox.sablecleanup.";
    private static final String PHOTO = "dev.rew1nd.sableschematicapi.";

    @SuppressWarnings("unchecked")
    private static <T> T field(Class<?> type, Object instance, String name) throws ReflectiveOperationException {
        var field = type.getDeclaredField(name);
        field.setAccessible(true);
        return (T)field.get(instance);
    }

    static void checkRequests(ServerLevel level, ServerPlayer player, ServerSubLevel ship) throws Exception {
        var server = level.getServer();
        var dimension = level.dimension().location();
        var list = Class.forName(CLEAN + "actions.SubLevelListBuilder")
            .getMethod("buildAndSend", ServerPlayer.class, ResourceLocation.class);
        checkQuery("cleanup", () -> list.invoke(null, player, dimension));
        var rename = Class.forName(CLEAN + "network.RenameSubLevelPayload");
        var payload = rename.getConstructor(UUID.class, ResourceLocation.class, String.class)
            .newInstance(ship.getUniqueId(), dimension, "Probe");
        var action = Class.forName(CLEAN + "actions.SubLevelActionExecutor")
            .getMethod("executeRename", ServerPlayer.class, rename);
        checkQuery("rename", () -> action.invoke(null, player, payload));
        var diagram = Class.forName(CLEAN + "diagram.DiagramRequestPayload");
        var request = diagram.getConstructor(UUID.class, ResourceLocation.class, boolean.class)
            .newInstance(ship.getUniqueId(), dimension, false);
        var draw = Class.forName(CLEAN + "diagram.DiagramExtractor")
            .getMethod("handle", ServerPlayer.class, diagram);
        checkQuery("diagram", () -> draw.invoke(null, player, request));

        var pending = Class.forName(CLEAN + "unloaded.UnloadedSubLevelLoader");
        var make = pending.getDeclaredConstructor();
        make.setAccessible(true);
        var loader = make.newInstance();
        var job = Class.forName(pending.getName() + "$Pending")
            .getDeclaredConstructor(ServerLevel.class, UUID.class, ChunkPos.class, int.class, int.class, Consumer.class, Consumer.class);
        job.setAccessible(true);
        List<Object> jobs = field(pending, loader, "pending");
        var found = new ArrayList<Object>();
        jobs.add(job.newInstance(level, ship.getUniqueId(), new ChunkPos(0, 0), 20, 5,
            (Consumer<Object>)found::add, (Consumer<String>)reason -> { throw new AssertionError(reason); }));
        var event = new ServerTickEvent.Post(() -> true, server);
        var tick = pending.getMethod("onServerTick", ServerTickEvent.Post.class);
        checkQuery("pending", () -> tick.invoke(loader, event));
        if (!found.equals(List.of(ship))) {
            throw new AssertionError("pending load failed");
        }

        var directory = Class.forName(PHOTO + "sublevel.SubLevelDirectoryService");
        Class.forName(PHOTO + "sublevel.PendingSubLevelDirectoryRemovalService");
        Class.forName(PHOTO + "network.BlueprintToolServerActions");
        var manage = Class.forName(PHOTO + "sublevel.SubLevelManagementService")
            .getMethod("rename", MinecraftServer.class, UUID.class, String.class);
        checkQuery("manage", () -> manage.invoke(null, server, ship.getUniqueId(), "ManagedProbe"));
        var record = ((Optional<?>)directory.getMethod("find", MinecraftServer.class, UUID.class)
            .invoke(null, server, ship.getUniqueId())).orElseThrow();
        var find = Class.forName(PHOTO + "sublevel.LoadedSubLevelTeleportService")
            .getMethod("findLoaded", MinecraftServer.class, record.getClass());
        checkQuery("find", () -> {
            if (!Optional.of(ship).equals(find.invoke(null, server, record))) {
                throw new AssertionError("wrong ship");
            }
        });
        var status = Class.forName(PHOTO + "compat.simulated.SimulatedPhysicsStaffLockCompat")
            .getMethod("isStatic", MinecraftServer.class, ResourceKey.class, UUID.class);
        checkQuery("static", () -> status.invoke(null, server, level.dimension(), ship.getUniqueId()));

        // A missing UUID keeps the source on the idle path. No external controller is required.
        var manager = Class.forName("com.enxv.aeronauticsstructuretool.compat.drivebywire.DriveByWireWorldSourceRefreshManager");
        var watcher = manager.getConstructor().newInstance();
        var source = Class.forName(manager.getName() + "$SourceKey")
            .getDeclaredConstructor(ResourceKey.class, UUID.class, BlockPos.class);
        source.setAccessible(true);
        var initial = Class.forName(manager.getName() + "$WatchedSource").getDeclaredMethod("initial");
        initial.setAccessible(true);
        Map<Object, Object> watched = field(manager, watcher, "watchedSources");
        var key = source.newInstance(level.dimension(), new UUID(17, 888), BlockPos.ZERO);
        var missing = ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("clock_probe", "gone"));
        var stale = source.newInstance(missing, new UUID(17, 889), BlockPos.ZERO);
        watched.put(stale, initial.invoke(null));
        watched.put(key, initial.invoke(null));
        var poll = manager.getMethod("onServerTickPost", ServerTickEvent.Post.class);
        checkQuery("drive", () -> {
            poll.invoke(watcher, event);
            if (watched.containsKey(stale) || !watched.containsKey(key)) {
                throw new AssertionError("watch lost or stale dimension retained");
            }
        });
        var idle = initial.getDeclaringClass().getDeclaredMethod("idleTicks");
        idle.setAccessible(true);
        if (!Integer.valueOf(1).equals(idle.invoke(watched.get(key)))) {
            throw new AssertionError("watch did not advance exactly once");
        }
    }

    static boolean checkRedirects(ServerLevel level) throws Exception {
        var type = Class.forName("com.verr1.synaxis.foundation.physics.PhysicsTrackRedirectBus");
        var ctor = type.getConstructors()[0];
        var ports = new ArrayList<>();
        for (var port : ctor.getParameterTypes()) {
            ports.add(Proxy.newProxyInstance(port.getClassLoader(), new Class<?>[] {port},
                (proxy, method, args) -> { throw new AssertionError("unused redirect port " + method); }));
        }
        var bus = ctor.newInstance(ports.toArray());
        var post = type.getDeclaredMethod("onServerTickPost", ServerTickEvent.Post.class);
        post.setAccessible(true);
        var event = new ServerTickEvent.Post(() -> true, level.getServer());
        Map<Object, Object> dirty = field(type, bus, "dirtyDimensions");
        var kind = Class.forName("com.verr1.synaxis.foundation.physics.redirect.RedirectKind").getEnumConstants()[0];
        dirty.put(level.dimension(), kind);
        dirty.put(level.getServer().overworld().dimension(), kind);
        var started = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        var worker = DimensionTickCoordinator.submitIdleLevel(level, () -> {
            started.countDown();
            try {
                if (!resume.await(4, TimeUnit.SECONDS)) {
                    throw new AssertionError("wait inside redirect lock");
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new AssertionError(ex);
            }
            synchronized (bus) {
                return true;
            }
        });
        boolean deferred;
        try {
            if (!started.await(4, TimeUnit.SECONDS)) {
                throw new AssertionError("no redirect overlap");
            }
            post.invoke(bus, event);
            deferred = dirty.equals(Map.of(level.dimension(), kind));
        } finally {
            resume.countDown();
            IndependentFactories.await(worker);
            IndependentFactories.acquire(level);
        }
        post.invoke(bus, event);
        ClockProbe.log("PHYSICS REDIRECT deferred=" + deferred + " drained=" + dirty.isEmpty());
        return deferred && dirty.isEmpty();
    }

    @SuppressWarnings("unchecked")
    static void checkTables() throws Exception {
        var service = Class.forName(PHOTO + "sublevel.RuntimeSubLevelStaticService");
        var lost = new ArrayList<String>();
        for (String name : List.of("locks", "pendingStates")) {
            var get = service.getDeclaredMethod(name, ResourceKey.class);
            get.setAccessible(true);
            Map<Object, Object> map = field(service, null, name.equals("locks") ? "LOCKS" : "PENDING_STATES");
            int initial = map.size();
            var ready = new CountDownLatch(8);
            var tasks = new ArrayList<Future<Integer>>();
            var keys = new ArrayList<ResourceKey<?>>();
            for (int i = 0; i < 4096; i++) {
                keys.add(ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("clock_probe", "table_" + i)));
            }
            Map<UUID, Boolean> pending = name.equals("pendingStates")
                ? (Map<UUID, Boolean>)get.invoke(null, keys.getFirst()) : null;
            int errors = 0;
            try (var pool = Executors.newFixedThreadPool(8)) {
                for (int start = 0; start < 8; start++) {
                    int offset = start;
                    tasks.add(pool.submit(() -> {
                        ready.countDown();
                        if (!ready.await(5, TimeUnit.SECONDS)) {
                            throw new AssertionError("missing writers");
                        }
                        int failures = 0;
                        for (int i = offset; i < keys.size(); i += 8) {
                            try {
                                Object result = get.invoke(null, keys.get(i));
                                if (result == null || result != get.invoke(null, keys.get(i))) failures++;
                                if (pending != null) pending.put(new UUID(18, i), (i & 1) == 0);
                            } catch (InvocationTargetException failure) {
                                if (!(failure.getCause() instanceof java.util.ConcurrentModificationException)) throw failure;
                                failures++;
                            }
                        }
                        return failures;
                    }));
                }
                for (var task : tasks) errors += task.get(10, TimeUnit.SECONDS);
            }
            int count = map.size() - initial;
            long present = keys.stream().filter(map::containsKey).count();
            if (pending != null) {
                for (int i = 0; i < keys.size(); i++) {
                    if (!Boolean.valueOf((i & 1) == 0).equals(pending.get(new UUID(18, i)))) errors++;
                }
                if (pending.size() != keys.size()) errors++;
            }
            ClockProbe.log("PHYSICS TABLE name=" + name + " count=" + count + " found=" + present + " errors=" + errors);
            if (count != keys.size() || present != keys.size() || errors != 0) {
                lost.add(name);
            } else {
                keys.forEach(map::remove);
            }
        }
        if (!lost.isEmpty()) throw new AssertionError("lost per-dimension tables " + lost);
    }
}
