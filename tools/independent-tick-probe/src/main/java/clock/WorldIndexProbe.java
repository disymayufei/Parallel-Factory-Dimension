package clock;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;

/** A fresh add-on manager each round. The worlds are real keys, no test objects are registered with them. */
final class WorldIndexProbe {
    private static final int ROUNDS = 1024;
    private static final String MAGNET = "dev.simulated_team.simulated.content.blocks.redstone_magnet.";
    private static final String TOOL = "com.enxv.aeronauticsstructuretool.toolgun.constraint.lifecycle.";

    @SuppressWarnings("unchecked")
    private static <T> T read(Object instance, String name) throws Exception {
        var f = instance.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return (T)f.get(instance);
    }

    private record Round(Object magnets, Map<LevelAccessor, ?> blocks, Map<LevelAccessor, ?> pairs,
                         Map<ServerLevel, Object> restores, Set<SubLevelContainer> observed,
                         Map<ServerLevel, Object> chunks) {}

    static void check(MinecraftServer server) throws Exception {
        var levels = new ArrayList<ServerLevel>();
        var containers = new ArrayList<SubLevelContainer>();
        for (var level : server.getAllLevels()) {
            IndependentFactories.acquire(level);
            var container = SubLevelContainer.getContainer(level);
            if (container != null) {
                levels.add(level);
                containers.add(container);
            }
            if (levels.size() == 4) break;
        }
        if (levels.size() != 4) throw new AssertionError("four real worlds required");
        var magnet = Class.forName(MAGNET + "MagnetMap");
        var consumer = Class.forName(MAGNET + "MagnetConsumer");
        var pair = Class.forName(MAGNET + "MagnetPair").getConstructor(Level.class, BlockPos.class, BlockPos.class);
        var make = Proxy.newProxyInstance(consumer.getClassLoader(), new Class<?>[] {consumer},
            (proxy, method, args) -> pair.newInstance(args));
        var register = magnet.getMethod("addMagnet", LevelAccessor.class, SectionPos.class, BlockPos.class);
        var addPair = magnet.getMethod("tryAddPair", Level.class, BlockPos.class, BlockPos.class, consumer);
        var lookup = magnet.getMethod("getPair", Level.class, BlockPos.class, BlockPos.class);
        var manager = Class.forName(TOOL + "ConstraintLifecycleManager").getConstructor();
        var rounds = new ArrayList<Round>();
        for (int i = 0; i < ROUNDS; i++) {
            var magnets = magnet.getConstructor().newInstance();
            var lifecycle = manager.newInstance();
            var monitor = read(lifecycle, "chunkLifecycle");
            rounds.add(new Round(magnets, read(magnets, "magnetMap"), read(magnets, "pairMap"),
                read(lifecycle, "restoreStates"), read(lifecycle, "observedContainers"), read(monitor, "statesByLevel")));
        }
        var start = new CyclicBarrier(levels.size());
        int errors = MachineProbe.overlap(levels.size(), index -> {
            var level = levels.get(index);
            int failed = 0;
            for (var round : rounds) {
                start.await(5, TimeUnit.SECONDS);
                try {
                    register.invoke(round.magnets, level, SectionPos.of(BlockPos.ZERO), BlockPos.ZERO);
                    addPair.invoke(round.magnets, level, BlockPos.ZERO, BlockPos.ZERO.above(), make);
                } catch (InvocationTargetException ex) {
                    if (!(ex.getCause() instanceof NullPointerException)) throw ex;
                    failed++;
                }
                // These are isolated manager tables. Exercise the exact operations used by listeners
                // without causing world/chunk loads or adding a real sublevel observer.
                round.restores.computeIfAbsent(level, unused -> new Object());
                round.observed.add(containers.get(index));
                round.chunks.computeIfAbsent(level, unused -> new LinkedHashMap<>());
            }
            return failed;
        });
        int blocks = 0, pairs = 0, restores = 0, observed = 0, chunks = 0;
        for (var round : rounds) {
            if (round.blocks.size() != 4 || !round.blocks.keySet().containsAll(levels)) blocks++;
            if (round.pairs.size() != 4 || !round.pairs.keySet().containsAll(levels)) pairs++;
            if (round.restores.size() != 4 || !round.restores.keySet().containsAll(levels)) restores++;
            if (round.observed.size() != 4 || !round.observed.containsAll(containers)) observed++;
            if (round.chunks.size() != 4 || !round.chunks.keySet().containsAll(levels)) chunks++;
            for (var level : levels) {
                if (lookup.invoke(round.magnets, level, BlockPos.ZERO, BlockPos.ZERO.above()) == null) errors++;
            }
        }
        ClockProbe.log("PHYSICS INDEX rounds=" + ROUNDS + " blocks=" + blocks + " pairs=" + pairs
            + " restores=" + restores + " observed=" + observed + " chunks=" + chunks + " errors=" + errors);
        if (blocks + pairs + restores + observed + chunks + errors != 0) throw new AssertionError("lost world entries");
    }
}
