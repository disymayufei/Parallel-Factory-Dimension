package probe;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import static probe.TickBench.check;

/**
 * Interleave an insertion by another level between two real iterator steps.
 * Fixtures are created on the owner thread. The writer only touches a table.
 */
final class BioTechCheck {
    private static final String PKG = "com.nobodiiiii.createbiotech.content.";
    private static final UUID FIRST = new UUID(2, 101), SECOND = new UUID(2, 102), OTHER = new UUID(2, 103);
    private static final AABB BOUNDS = new AABB(BlockPos.ZERO);
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private final ServerLevel level, other;
    private final LivingEntity animal, second;

    private BioTechCheck(MinecraftServer server) {
        level = server.overworld();
        other = server.getLevel(Level.NETHER);
        check(other != null, "missing nether");
        animal = EntityType.PIG.create(level);
        second = EntityType.PIG.create(other);
        check(animal != null && second != null, "test entities");
    }

    static void run(MinecraftServer server, boolean baseline) throws Exception {
        var checker = new BioTechCheck(server);
        try {
            checker.deaths(baseline);
            checker.surgery(baseline);
            if (!baseline) {
                checker.carried();
            }
        } finally {
            checker.writer.shutdownNow();
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, Object> table(Class<?> type, String name) throws Exception {
        var field = type.getDeclaredField(name);
        field.setAccessible(true);
        var result = (Map<UUID, Object>) field.get(null);
        check(result.isEmpty(), "requires an empty test instance " + name);
        return result;
    }

    private Runnable insert(Map<UUID, Object> table, Object foreign) {
        var once = new AtomicBoolean();
        return () -> {
            if (once.compareAndSet(false, true)) {
                CompletableFuture.runAsync(() -> table.put(OTHER, foreign), writer)
                    .orTimeout(5, TimeUnit.SECONDS).join();
            }
        };
    }

    private static boolean race(Method method, Object argument) throws Exception {
        try {
            method.invoke(null, argument);
            return false;
        } catch (InvocationTargetException e) {
            if (!(e.getCause() instanceof ConcurrentModificationException error)) {
                throw e;
            }
            for (var frame : error.getStackTrace()) {
                if (frame.getClassName().equals(method.getDeclaringClass().getName())
                        && frame.getMethodName().equals(method.getName())) {
                    System.out.println("PROBE_BIO_REPRO " + frame);
                    return true;
                }
            }
            throw e;
        }
    }

    private void deaths(boolean baseline) throws Exception {
        var type = Class.forName(PKG + "slimemimic.SlimeMimicDeathHandler");
        var pending = table(type, "PENDING");
        var tick = type.getDeclaredMethod("onLevelTick", LevelTickEvent.Post.class);
        var unload = type.getDeclaredMethod("onLevelUnload", LevelEvent.Unload.class);
        tick.setAccessible(true);
        unload.setAccessible(true);
        var create = Class.forName(type.getName() + "$PendingDeath").getDeclaredConstructors()[0];
        create.setAccessible(true);
        var post = new LevelTickEvent.Post(() -> true, level);
        var payload = new LivingDeathEvent(second, second.damageSources().generic());
        var foreign = create.newInstance(payload, other, BOUNDS, List.of(), List.of(), other.getGameTime(), null, false);
        int rounds = baseline ? 1 : 256;
        try {
            for (int i = 0; i < rounds; i++) {
                var signal = insert(pending, foreign);
                boolean canceled = i % 2 != 0;
                var event = new LivingDeathEvent(animal, animal.damageSources().generic()) {
                    @Override public boolean isCanceled() {
                        signal.run();
                        return canceled;
                    }
                };
                var local = create.newInstance(event, level, BOUNDS, List.of(), List.of(), level.getGameTime(), null, false);
                pending.put(FIRST, local);
                pending.put(SECOND, local);
                check(race(tick, post) == baseline, "unexpected mimic iterator outcome");
                check(pending.get(OTHER) == foreign, "foreign death not recorded");
                if (!baseline) {
                    check(pending.size() == (canceled ? 1 : 3), "missed cancellation or early expiry");
                    unload.invoke(null, new LevelEvent.Unload(level));
                    check(pending.size() == 1 && pending.get(OTHER) == foreign, "wrong level unload");
                    unload.invoke(null, new LevelEvent.Unload(other));
                    check(pending.isEmpty(), "death leak");
                }
            }
        } finally {
            pending.clear();
        }
        System.out.println("PROBE_BIO_DEATH baseline=" + baseline + " rounds=" + rounds
            + " table=" + pending.getClass().getSimpleName());
    }

    @SuppressWarnings("unchecked")
    private void carried() throws Exception {
        var field = Class.forName(PKG + "slimemimic.SlimeMimicCarriedDrops").getDeclaredField("PENDING");
        field.setAccessible(true);
        var pending = (Map<LivingEntity, List<?>>) field.get(null);
        check(pending.isEmpty(), "dirty carried drop table");
        var jobs = new ArrayList<CompletableFuture<Void>>();
        var pool = Executors.newFixedThreadPool(8);
        try {
            for (int i = 0; i < 8; i++) {
                var entity = EntityType.PIG.create(i % 2 == 0 ? level : other);
                check(entity != null, "missing test entity");
                jobs.add(CompletableFuture.runAsync(() -> {
                    for (int round = 0; round < 2048; round++) {
                        var payload = new ArrayList<>();
                        check(pending.put(entity, payload) == null, "unexpected duplicate");
                        check(pending.remove(entity) == payload, "missing carried drop snapshot");
                    }
                }, pool));
            }
            for (var job : jobs) {
                job.get(10, TimeUnit.SECONDS);
            }
            check(pending.isEmpty(), "uncleared carried drops");
            System.out.println("PROBE_BIO_CARRIED transfers=16384 table=" + pending.getClass().getSimpleName());
        } finally {
            pool.shutdownNow();
        }
    }

    private void surgery(boolean baseline) throws Exception {
        var type = Class.forName(PKG + "surgery.SurgicalTableSupportManager");
        var pending = table(type, "PENDING_RELEASES");
        var expire = type.getDeclaredMethod("expireGeometry", ServerLevel.class);
        expire.setAccessible(true);
        var create = Class.forName(type.getName() + "$PendingRelease").getDeclaredConstructors()[0];
        create.setAccessible(true);
        var foreign = create.newInstance(other, BlockPos.ZERO, Map.of(), BOUNDS, other.getGameTime());
        int rounds = baseline ? 1 : 256;
        try {
            for (int i = 0; i < rounds; i++) {
                var signal = insert(pending, foreign);
                var expected = new HashMap<Object, Object>() {
                    @Override public Collection<Object> values() {
                        signal.run();
                        return super.values();
                    }
                };
                var local = create.newInstance(level, BlockPos.ZERO, expected, BOUNDS, level.getGameTime() - 8L);
                pending.put(FIRST, local);
                pending.put(SECOND, local);
                check(race(expire, level) == baseline, "unexpected surgical iterator outcome");
                check(pending.get(OTHER) == foreign, "foreign release not recorded");
                if (!baseline) {
                    check(pending.size() == 1, "expired local release was not removed");
                }
                pending.clear();
            }
        } finally {
            pending.clear();
        }
        System.out.println("PROBE_BIO_SURGERY baseline=" + baseline + " rounds=" + rounds
            + " table=" + pending.getClass().getSimpleName());
    }
}
