package clock;

import com.mojang.authlib.GameProfile;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ServerLevelData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;

/** Disposable, loopback-only NeoForge fixture. Never install on a real world. */
@Mod("clock_probe")
@EventBusSubscriber(modid = "clock_probe")
public class MagnetProbe {
    private static boolean ran;

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) throws Exception {
        var server = event.getServer();
        if (ran || server.getTickCount() < 12 || !"disposable".equals(System.getProperty("clock.probe"))) return;
        ran = true;
        try {
            run(server.overworld(), "fix17".equals(System.getProperty("clock.mode")));
        } finally {
            server.halt(false);
        }
    }

    static Field field(Class<?> type, String key) throws Exception {
        Field f = type.getDeclaredField(key);
        f.setAccessible(true);
        return f;
    }

    private static void run(ServerLevel level, boolean patched) throws Exception {
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("simulated:redstone_magnet"));
        var pos = new BlockPos(4, 200, 4);
        level.setBlock(pos, block.defaultBlockState(), 3);
        var be = level.getBlockEntity(pos);
        var type = be.getClass();
        var spawn = type.getDeclaredMethod("spawnParticles");
        spawn.setAccessible(true);
        field(type, "signalStrength").setInt(be, 15);
        var particles = (Set<?>) field(type, "particleEmitters").get(be);
        var player = new FakePlayer(level, new GameProfile(new UUID(1, 2), "MagnetViewer"));
        player.setPos(4, 200, 4);
        level.players().add(player);
        try {
            level.random.setSeed(28349);
            try {
                for (int i = 0; i < 256 && particles.isEmpty(); i++) spawn.invoke(be);
                if (!patched || particles.isEmpty()) throw new AssertionError("unregistered magnet");
                System.out.println("MAGNET unregistered=pass");
            } catch (java.lang.reflect.InvocationTargetException failure) {
                if (patched || !(failure.getCause() instanceof UnsupportedOperationException)) throw failure;
                System.out.println("MAGNET unregistered=immutable-list");
            }
        } finally {
            level.players().remove(player);
            particles.clear();
        }
        var sources = new ArrayList<Object>();
        var sets = new ArrayList<Set<?>>();
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 4; z++) {
                var location = new BlockPos(x * 2, 200, z * 2);
                level.setBlock(location, block.defaultBlockState(), 3);
                var other = level.getBlockEntity(location);
                var behaviour = field(type, "magnet").get(other);
                behaviour.getClass().getMethod("initialize").invoke(behaviour);
                field(type, "signalStrength").setInt(other, 15);
                sources.add(other);
                sets.add((Set<?>) field(type, "particleEmitters").get(other));
            }
        }
        var moment = type.getMethod("setMagneticMoment", Vector3d.class);
        var before = (Vector3d) moment.invoke(be, new Vector3d());
        int reference = 0;
        long sequence = 0;
        for (String mode : new String[]{"near", "far", "empty", "nearAgain"}) {
            if (!mode.equals("empty")) {
                player.setPos(4, mode.equals("far") ? 100 : 200, 4);
                level.players().add(player);
            }
            try {
                var elapsed = new long[7];
                int count = 0;
                for (int pass = -2; pass < elapsed.length; pass++) {
                    level.random.setSeed(28349);
                    count = 0;
                    long start = System.nanoTime();
                    for (int i = 0; i < 625; i++) {
                        ((ServerLevelData) level.getLevelData()).setGameTime(level.getGameTime() + 1);
                        for (int j = 0; j < sources.size(); j++) {
                            spawn.invoke(sources.get(j));
                            count += sets.get(j).size();
                            sets.get(j).clear();
                        }
                    }
                    if (pass >= 0) elapsed[pass] = System.nanoTime() - start;
                }
                var nearby = (HashMap<?, ?>) field(type, "nearbyMagnetPositions").get(be);
                if (nearby.size() < 2) throw new AssertionError("no neighbours");
                Arrays.sort(elapsed);
                long next = level.random.nextLong();
                System.out.println("MAGNET " + mode + " emitters=" + count + " next=" + next
                    + " neighbours=" + nearby.size() + " medianNs=" + elapsed[3]);
                if (mode.equals("near")) {
                    reference = count;
                    sequence = next;
                }
                boolean visible = mode.startsWith("near");
                if (reference == 0 || count != (visible || !patched ? reference : 0) || next != sequence) {
                    throw new AssertionError(mode);
                }
            } finally {
                level.players().remove(player);
            }
        }
        if (before.lengthSquared() == 0 || !before.equals(moment.invoke(be, new Vector3d()))) {
            throw new AssertionError("moment changed");
        }
        if (patched) {
            var cached = field(type, "dimparallel_factory$visualMoment");
            level.players().add(player);
            try {
                for (int i = 0; i < 256 && particles.isEmpty(); i++) spawn.invoke(be);
            } finally {
                level.players().remove(player);
                particles.clear();
            }
            Object full = cached.get(be);
            if (full == null) throw new AssertionError("moment not cached");
            level.players().add(player);
            try {
                for (int i = 0; i < 256 && particles.isEmpty(); i++) spawn.invoke(be);
                if (particles.isEmpty() || cached.get(be) != full) throw new AssertionError("same tick miss");
            } finally {
                level.players().remove(player);
            }
            // Existing emitters still need map updates when their viewer leaves.
            field(type, "signalStrength").setInt(be, 7);
            for (int i = 0; i < 512 && particles.size() == 1; i++) spawn.invoke(be);
            var reduced = cached.get(be);
            var expectedMoment = (Vector3d) moment.invoke(be, new Vector3d());
            var actual = (Vector3d) reduced.getClass().getMethod("copyTo", Vector3d.class).invoke(reduced, new Vector3d());
            if (reduced == full || !actual.equals(expectedMoment) || actual.equals(before)) {
                throw new AssertionError("stale signal or live emitter");
            }
            field(type, "signalStrength").setInt(be, 15);
            particles.clear();
            System.out.println("MAGNET cache=reused signal=refreshed active=preserved");
        }
        var emitter = Class.forName(type.getName() + "$MagnetParticleEmitter");
        var ctor = emitter.getDeclaredConstructor(Vector3d.class, HashMap.class, int.class, Level.class, boolean.class);
        ctor.setAccessible(true);
        var nudge = field(emitter, "newNudge");
        var vectors = new HashMap<Vector3d, Vector3d>();
        vectors.put(new Vector3d(1, 2, 3), new Vector3d(0, 0, 3));
        vectors.put(new Vector3d(4, 3, 5), new Vector3d(1, 0, 0));
        var expected = new Vector3d[8];
        for (int i = 0; i < 8; i++) {
            expected[i] = (Vector3d) nudge.get(ctor.newInstance(new Vector3d(i, 4, 3), vectors, 10, level, i % 2 == 0));
            if (!expected[i].isFinite()) throw new AssertionError();
        }
        System.out.println("MAGNET vectors=" + Arrays.hashCode(expected) + " moment=" + before);
        if (patched) {
            try (var pool = Executors.newFixedThreadPool(8)) {
                var results = new ArrayList<Future<Void>>();
                for (int i = 0; i < 8; i++) {
                    int id = i;
                    results.add(pool.submit(() -> {
                        for (int j = 0; j < 10000; j++) {
                            var obj = ctor.newInstance(new Vector3d(id, 4, 3), vectors, 10, level, id % 2 == 0);
                            if (!expected[id].equals(nudge.get(obj))) throw new AssertionError("RK4 race");
                        }
                        return null;
                    }));
                }
                for (var result : results) result.get();
            }
        }
        System.out.println("MAGNET_PASS patched=" + patched);
    }
}
