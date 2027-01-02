package probe;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.simibubi.create.content.kinetics.drill.CobbleGenOptimisation;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Disposable-server test of Create's actual fluid interaction, including its simulated world. */
@EventBusSubscriber(modid = "flush_probe")
public final class DrillProbe {
    private static int tick;
    private static final Map<ServerLevel, BlockPos> drills = new IdentityHashMap<>();
    private static final Set<Thread> workers = ConcurrentHashMap.newKeySet();
    private static final AtomicInteger good = new AtomicInteger();
    private static final AtomicInteger bad = new AtomicInteger();

    private static boolean check(ServerLevel level, BlockPos pos) {
        var config = CobbleGenOptimisation.getConfig(level, pos.north(), Direction.SOUTH);
        return config != null && CobbleGenOptimisation.determineOutput(level, pos, config).is(Blocks.COBBLESTONE);
    }

    @SubscribeEvent
    public static void pre(ServerTickEvent.Pre event) {
        if (++tick == 16) {
            var drill = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:mechanical_drill"));
            for (var level : event.getServer().getAllLevels()) {
                if (!level.dimension().location().getPath().startsWith("factory/")) {
                    continue;
                }
                var pos = new BlockPos(10, 67, 2 + drills.size());
                drills.put(level, pos);
                for (var p : BlockPos.betweenClosed(pos.offset(-2, -1, -1), pos.offset(2, 0, 1))) {
                    level.setBlockAndUpdate(p, Blocks.STONE.defaultBlockState());
                }
                level.setBlockAndUpdate(pos, Blocks.COBBLESTONE.defaultBlockState());
                level.setBlockAndUpdate(pos.north(), drill.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.SOUTH));
                level.setBlockAndUpdate(pos.east(), Blocks.WATER.defaultBlockState());
                level.setBlockAndUpdate(pos.west(), Blocks.LAVA.defaultBlockState());
                if (!check(level, pos)) {
                    throw new AssertionError("Serial generator setup failed");
                }
            }
        }
        if (tick == 61) {
            boolean pass = good.get() == 360 && bad.get() == 0 && workers.size() > 1;
            System.out.println("DRILL_" + (pass ? "PASS" : "FAIL") + " workers=" + workers.size()
                + " cobblestone=" + good + " missed=" + bad);
        }
    }

    @SubscribeEvent
    public static void level(LevelTickEvent.Pre event) {
        if (tick >= 25 && tick <= 60 && event.getLevel() instanceof ServerLevel level
                && drills.containsKey(level) && DimensionTickCoordinator.isParallelThread()) {
            workers.add(Thread.currentThread());
            (check(level, drills.get(level)) ? good : bad).incrementAndGet();
        }
    }
}
