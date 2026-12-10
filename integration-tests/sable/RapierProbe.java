package probe;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod("rapierprobe")
public final class RapierProbe {
    public static final AtomicInteger collisions = new AtomicInteger();
    public static final AtomicInteger physicsEdits = new AtomicInteger();
    private final ArrayList<ServerLevel> levels = new ArrayList<>();
    private final ArrayList<SubLevel> bodies = new ArrayList<>();
    private final CountDownLatch workers = new CountDownLatch(3);
    private final AtomicInteger edits = new AtomicInteger();
    private final BlockPos floor = new BlockPos(7, 74, 7);

    public RapierProbe() throws Exception {
        var bridge = Class.forName("dev.ryanhcode.sable.physics.impl.rapier.Rapier3D", false, getClass().getClassLoader());
        var nativeMethods = Arrays.stream(bridge.getDeclaredMethods()).filter(m -> Modifier.isNative(m.getModifiers())).toList();
        check(nativeMethods.stream().allMatch(m -> Modifier.isStatic(m.getModifiers()) && Modifier.isSynchronized(m.getModifiers())),
            "unprotected native entry in loaded Sable jar");
        for (String name : java.util.List.of("step", "changeBlock", "newVoxelCollider")) {
            check(nativeMethods.stream().anyMatch(m -> name.equals(m.getName())), name);
        }
        System.out.println("RAPIER_BRIDGE verified=" + nativeMethods.size());
        NeoForge.EVENT_BUS.addListener(this::server);
        NeoForge.EVENT_BUS.addListener(this::world);
    }

    private static void check(boolean value, String detail) {
        if (!value) { throw new AssertionError(detail); }
    }

    private void server(ServerTickEvent.Post event) {
        var server = event.getServer();
        int tick = server.getTickCount();
        if (tick == 4) {
            check(DimensionTickCoordinator.isEnabled(), "expected parallel workers");
            for (int index = 0; index < 3; index++) {
                String id;
                try {
                    id = FactoryRuntime.require(server).ensureOwned(new UUID(0, index + 1));
                } catch (java.io.IOException error) {
                    throw new java.io.UncheckedIOException(error);
                }
                var level = FactoryRuntime.loader(server).load(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id))).orElseThrow();
                level.setChunkForced(0, 0, true);
                levels.add(level);
            }
        }
        if (tick == 20) {
            for (var level : levels) {
                CallbackProbe.prepare(level);
                for (var pos : BlockPos.betweenClosed(floor.offset(-2, 0, -2), floor.offset(2, 0, 2))) {
                    level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(pos, Blocks.MELON.defaultBlockState());
                }
                var source = server.createCommandSourceStack().withLevel(level);
                var dispatcher = server.getCommands().getDispatcher();
                var command = Arrays.stream(dispatcher.getAllUsage(dispatcher.getRoot().getChild("sable"), source, false))
                    .filter(u -> u.contains("assemble area <from> <to>")).findFirst().orElseThrow();
                level.setBlockAndUpdate(floor.above(12), Blocks.IRON_BLOCK.defaultBlockState());
                server.getCommands().performPrefixedCommand(source, "sable " + command.replace("<from>", "7 86 7").replace("<to>", "7 86 7"));
                bodies.add(SubLevelContainer.getContainer(level).getAllSubLevels().getFirst());
            }
        }
        if (tick == 160) {
            check(edits.get() == 3 * 100, "missing parallel block edits: " + edits);
            check(physicsEdits.get() > 0 && collisions.get() > 0, "missing physical callback: " + collisions + " / " + physicsEdits);
            for (int i = 0; i < levels.size(); i++) {
                var level = levels.get(i);
                CallbackProbe.verify(level);
                var y = bodies.get(i).logicalPose().position().y();
                check(y < 84 && y > 72 && !level.getBlockState(floor).is(Blocks.MELON), "collision outcome " + level + " y=" + y);
            }
            System.out.println("RAPIER_PASS worlds=3 edits=" + edits + " fragileHits=" + collisions + " physicsNotifications=" + physicsEdits);
            server.halt(false);
        }
    }

    private void world(LevelTickEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !levels.contains(level)) { return; }
        int tick = level.getServer().getTickCount();
        if (tick < 25 || tick >= 125) { return; }
        check(DimensionTickCoordinator.getCurrentDimension() == level && DimensionTickCoordinator.isParallelThread(), "wrong owner thread");
        if (tick == 25) {
            workers.countDown();
            try {
                check(workers.await(5, TimeUnit.SECONDS), "the three factory ticks did not overlap");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        }
        var block = tick % 2 == 0 ? Blocks.COPPER_BLOCK : Blocks.CHISELED_STONE_BRICKS;
        check(level.setBlockAndUpdate(floor.east(2).above(2), block.defaultBlockState()), "missed block edit");
        edits.incrementAndGet();
    }
}
