package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.core.SableStepChanges;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.performance.FactoryHeatControl;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;

/** Exercise real native stepping of independent Sable worlds and an ordinary overworld. */
final class FactoryPhysics {
    private static final Map<ServerLevel, Body> bodies = new LinkedHashMap<>();
    private static final AtomicInteger editing = new AtomicInteger(), overlap = new AtomicInteger();
    private static final BlockPos floor = new BlockPos(7, 74, 7);
    private static final boolean soak = mode.equals("managed-physics-soak");
    private static final boolean measureSaves = soak && Files.isRegularFile(java.nio.file.Path.of(".measure-factory-saves"));
    private static final boolean recover = mode.equals("managed-physics-recover");
    private static final List<ServerLevel> worlds = new ArrayList<>();
    private static volatile boolean running;
    private static volatile boolean delaying;
    private static int saved, started, checkpoints;

    private static final class Body {
        final SubLevel ship;
        int updates;
        int effects;
        int phase;
        int lastCheck;
        Body(SubLevel ship) {
            this.ship = ship;
        }
    }

    static void assemble(MinecraftServer server, ServerLevel world) {
        var container = SubLevelContainer.getContainer(world);
        check(container != null && container.getAllSubLevels().isEmpty(), "unexpected loaded sub-level");
        for (var pos : BlockPos.betweenClosed(floor.offset(-2, 0, -2), floor.offset(2, 0, 2))) {
            world.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            world.setBlockAndUpdate(pos, Blocks.MELON.defaultBlockState());
        }
        var source = server.createCommandSourceStack().withLevel(world);
        var dispatcher = server.getCommands().getDispatcher();
        var command = Arrays.stream(dispatcher.getAllUsage(dispatcher.getRoot().getChild("sable"), source, false))
            .filter(u -> u.contains("assemble area <from> <to>")).findFirst().orElseThrow();
        world.setBlockAndUpdate(floor.above(12), Blocks.IRON_BLOCK.defaultBlockState());
        server.getCommands().performPrefixedCommand(source, "sable " + command.replace("<from>", "7 86 7").replace("<to>", "7 86 7"));
        check(container.getAllSubLevels().size() == 1, "failed assembly");
        bodies.put(world, new Body(container.getAllSubLevels().getFirst()));
    }

    static void before(Object world) {
        if (!running || !(world instanceof ServerLevel level)) {
            return;
        }
        var body = bodies.get(level);
        if (body == null) {
            return;
        }
        boolean factory = level != level.getServer().overworld();
        check(IndependentFactories.independentWorker() == factory, "wrong thread");
        if (factory) {
            check(level == DimensionTickCoordinator.getCurrentDimension(), "worker owns a different dimension");
        }
        overlap.accumulateAndGet(editing.incrementAndGet(), Math::max);
        int expected = body.updates + 1;
        SableStepChanges.step(level, () -> check(SableStepChanges.enqueueWorldEffect(level, () -> {
            check(Thread.currentThread() == level.getServer().getRunningThread(), "effect on wrong thread");
            check(body.updates == expected && ++body.effects == expected, "early, late or repeated contact effect");
        }), "contact not accepted"));
        // A continuous minute at 82 ms intentionally triggers factory heat protection. Use short
        // bursts for long runs and let a recovered factory complete its normal cooling trial.
        if (recover ? level == fast && body.updates % 61 == 17
                : level == slow && (!soak || body.updates % 40 < 5)) {
            delaying = true;
            long end = System.nanoTime() + 82 * MS;
            long left;
            while ((left = end - System.nanoTime()) > 0) {
                LockSupport.parkNanos(left);
            }
            delaying = false;
        }
        var block = (body.updates + body.phase) % 2 == 0 ? Blocks.COPPER_BLOCK : Blocks.CHISELED_STONE_BRICKS;
        check(level.setBlockAndUpdate(floor.east(2).above(2), block.defaultBlockState()), "missed contact edit");
        body.updates++;
        editing.decrementAndGet();
    }

    static void tick(MinecraftServer server) throws java.io.IOException {
        var manifest = server.getWorldPath(LevelResource.ROOT).resolve("clock-physics.tsv");
        if (ticks == 8) {
            var service = FactoryRuntime.require(server);
            check(!soak || !Files.exists(manifest), "soak needs a fresh test world");
            for (int i = 1; i <= (soak || recover ? 8 : 2); i++) {
                var id = service.ensureOwned(new UUID(17, i));
                var level = recover ? server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id)))
                    : load(server, id);
                check(level != null, "factory not restored " + id);
                worlds.add(level);
            }
            slow = worlds.getFirst();
            fast = worlds.get(1);
            server.overworld().setChunkForced(0, 0, true);
            worlds.add(server.overworld());
        }
        if (recover && ticks == 20) {
            String id = slow.dimension().location().toString();
            if (FactoryRuntime.require(server).heatLock(id) != 0) {
                FactoryHeatControl.trial(server, new UUID(17, 1), id);
                log("PHYSICS recovered heat lock, trial started");
            }
        }
        if (ticks == 90) {
            IndependentFactories.quiesce(server);
            if (recover) {
                var lines = Files.readAllLines(manifest);
                check(lines.size() == worlds.size(), "checkpoint size");
                for (int i = 0; i < worlds.size(); i++) {
                    var world = worlds.get(i);
                    var fields = lines.get(i).split("\t");
                    check(world.dimension().location().toString().equals(fields[0]), "wrong dimension");
                    var ship = SubLevelContainer.getContainer(world).getSubLevel(UUID.fromString(fields[1]));
                    check(ship != null && Math.abs(ship.logicalPose().position().y() - Double.parseDouble(fields[2])) < 0.1,
                        "body missing or moved on restart " + fields[0]);
                    var body = new Body(ship);
                    body.phase = Integer.parseInt(fields[3]) % 2;
                    check(world.getBlockState(floor.east(2).above(2)).is(body.phase == 1
                        ? Blocks.COPPER_BLOCK : Blocks.CHISELED_STONE_BRICKS), "last edit lost " + fields[0]);
                    bodies.put(world, body);
                }
                log("PHYSICS recovered=" + bodies.size());
            } else {
                worlds.forEach(world -> assemble(server, world));
                log("PHYSICS assembled=" + bodies.size());
            }
            running = true;
            started = ticks;
        }
        if (!running) {
            return;
        }
        if (saved == 0 && ticks - started >= 16 && delaying) {
            check(server.saveEverything(false, true, true) && editing.get() == 0, "save did not quiesce");
            saved = ticks;
        }
        int elapsed = ticks - started;
        if (measureSaves && elapsed >= 520 && elapsed <= 820 && elapsed % 20 == 0) {
            int index = (elapsed - 520) / 20;
            boolean enable = index % 4 == 1 || index % 4 == 2;
            boolean previous = DimParallelConfig.overlapFactoryDataWrites;
            try {
                check(DimParallelConfig.overlapChunkWrites, "benchmark requires chunk pre-submission");
                DimParallelConfig.overlapFactoryDataWrites = enable;
                long startNanos = System.nanoTime();
                check(server.saveEverything(false, true, true) && editing.get() == 0, "benchmark save");
                log("PAIRED_SAVE index=" + index + " enabled=" + enable + " elapsedUs="
                    + (System.nanoTime() - startNanos) / 1000);
            } finally {
                DimParallelConfig.overlapFactoryDataWrites = previous;
            }
        }
        if ((soak || recover) && elapsed > 0 && elapsed % 500 == 0) {
            check(server.saveEverything(false, true, true) && editing.get() == 0, "checkpoint save");
            var mx = ManagementFactory.getThreadMXBean();
            var deadlocks = mx.findDeadlockedThreads();
            if (deadlocks != null) {
                throw new AssertionError(Arrays.toString(mx.getThreadInfo(deadlocks, true, true)));
            }
            int total = 0;
            for (var body : bodies.values()) {
                check(!body.ship.isRemoved() && body.updates == body.effects, "checkpoint mismatch");
                check(body.updates > body.lastCheck, "world stopped advancing " + body.ship.getUniqueId());
                body.lastCheck = body.updates;
                total += body.effects;
            }
            log("PHYSICS checkpoint=" + ++checkpoints + " elapsed=" + elapsed + " effects=" + total
                + " threads=" + mx.getThreadCount() + " deadlocks=0");
        }
        if (elapsed < (soak ? 12_000 : recover ? 600 : 210)) {
            return;
        }
        IndependentFactories.beforeSave(server);
        running = false;
        check(saved > 0 && overlap.get() >= 2, "missing overlap or live save");
        check(FactoryRuntime.require(server).heatLock(slow.dimension().location().toString()) == 0,
            "slow factory still heat-locked");
        var snapshot = new ArrayList<String>();
        for (var entry : bodies.entrySet()) {
            var level = entry.getKey();
            var body = entry.getValue();
            double y = body.ship.logicalPose().position().y();
            boolean hit = !level.getBlockState(floor).is(Blocks.MELON);
            check(body.effects == body.updates, "missing contact effect at save");
            log("PHYSICS world=" + level.dimension().location() + " edits=" + body.updates + " effects=" + body.effects
                + " y=" + y + " hit=" + hit);
            check(body.updates >= 60 && hit && y < 84 && y > 72, "collision failed for " + level);
            snapshot.add(level.dimension().location() + "\t" + body.ship.getUniqueId() + "\t" + y + "\t" + body.updates);
        }
        if (soak) {
            Files.write(manifest, snapshot);
        }
        log("PHYSICS PASS bodies=" + bodies.size() + " overlap=" + overlap + " savedAt=" + saved
            + " checkpoints=" + checkpoints);
        log("DONE");
        server.halt(false);
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
