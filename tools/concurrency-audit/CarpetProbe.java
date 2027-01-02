package probe;

import java.util.*;
import cn.disy920.dimparallel_factory.factory.FactoryChunkPins;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.apache.commons.lang3.tuple.Pair;

/** Track ten existing levels, then create an eleventh during the session. */
@EventBusSubscriber(modid = "flush_probe")
public final class CarpetProbe {
    private static int ticks;
    private static Class<?> reporter;
    private static ServerLevel extra;
    private static final Map<ServerLevel, Long> start = new IdentityHashMap<>();

    @SubscribeEvent
    public static void pre(ServerTickEvent.Pre event) throws Exception {
        if (++ticks == 5 && ModList.get().isLoaded("carpet") && !Boolean.getBoolean("probe.skipTracking")) {
            reporter = Class.forName("carpet.utils.SpawnReporter");
            var server = event.getServer();
            reporter.getMethod("startTracking", MinecraftServer.class, BoundingBox.class).invoke(null, server, null);
            System.out.println("CARPET_START levels=" + server.levelKeys().size());
        }
        if (ticks == 67 && reporter != null) {
            var server = event.getServer();
            var before = Set.copyOf(server.levelKeys());
            var id = FactoryRuntime.require(server).ensureOwned(new UUID(31, 777));
            var key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id));
            if (before.contains(key)) {
                throw new AssertionError("Expected a new factory");
            }
            extra = FactoryRuntime.loader(server).load(key).orElseThrow();
            FactoryChunkPins.TICKETS.forceChunk(extra, BlockPos.ZERO, 0, 0, true, true);
            extra.getChunkAt(BlockPos.ZERO);
        }
    }

    private static long count(ServerLevel level, String field) throws Exception {
        Object n = ((Map<?, ?>) reporter.getField(field).get(null)).get(Pair.of(level.dimension(), MobCategory.MONSTER));
        return n == null ? 0L : ((Number) n).longValue();
    }

    @SubscribeEvent
    public static void post(ServerTickEvent.Post event) throws Exception {
        if (reporter == null || (ticks != 20 && ticks != 75)) {
            return;
        }
        int readable = 0;
        int accurate = 0;
        for (var level : event.getServer().getAllLevels()) {
            if (level == extra || !level.dimension().location().getPath().startsWith("factory/")) {
                continue;
            }
            long total = count(level, "overall_spawn_ticks");
            if (ticks == 20) {
                start.put(level, total);
                continue;
            }
            long done = count(level, "spawn_ticks_full") + count(level, "spawn_ticks_succ") + count(level, "spawn_ticks_fail");
            if (total == done && total - start.get(level) == 55) {
                accurate++;
            } else {
                System.out.println("CARPET_COUNTER total=" + total + " finished=" + done + " delta=" + (total - start.get(level)));
            }
            try {
                reporter.getMethod("getRecentSpawns", Level.class, MobCategory.class).invoke(null, level, MobCategory.MONSTER);
                readable++;
            } catch (ReflectiveOperationException ex) {
                System.out.println("CARPET_READ_FAILED " + ex.getCause());
            }
        }
        if (ticks == 75) {
            reporter.getMethod("getRecentSpawns", Level.class, MobCategory.class).invoke(null, extra, MobCategory.MONSTER);
            reporter.getMethod("makeTrackingReport", Level.class).invoke(null, extra);
            long total = count(extra, "overall_spawn_ticks");
            long done = count(extra, "spawn_ticks_full") + count(extra, "spawn_ticks_succ") + count(extra, "spawn_ticks_fail");
            System.out.println("CARPET_DYNAMIC_" + (total == done && total > 0 ? "PASS" : "FAIL")
                + " total=" + total + " done=" + done);
            System.out.println("CARPET_" + (readable == 10 && accurate == 10 ? "PASS" : "FAIL")
                + " readable=" + readable + " accurate=" + accurate);
            reporter.getMethod("stopTracking", MinecraftServer.class).invoke(null, event.getServer());
        }
    }
}
