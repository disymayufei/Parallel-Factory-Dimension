package probe;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.FactoryChunkPins;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import dev.ryanhcode.sable.physics.chunk.VoxelNeighborhoodState;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

@Mod("voxel_probe")
@EventBusSubscriber(modid = "voxel_probe")
public class VoxelProbe {
    private static final List<ServerLevel> levels = new ArrayList<>();
    private static final List<BlockState> states = new ArrayList<>();
    private static final Set<Long> threads = ConcurrentHashMap.newKeySet();
    private static final AtomicInteger checked = new AtomicInteger();
    private static final BlockPos pos = new BlockPos(5, 66, 5);
    private static final long chunk = new ChunkPos(pos).toLong();
    private static int tick;
    private static int warmup;

    @SubscribeEvent
    public static void pre(ServerTickEvent.Pre event) throws Exception {
        var server = event.getServer();
        if (++tick == 8) {
            for (var block : BuiltInRegistries.BLOCK) {
                if (BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft") && !block.hasDynamicShape()) {
                    states.addAll(block.getStateDefinition().getPossibleStates());
                }
            }
            for (int i = 0; i < 8; i++) {
                var id = FactoryRuntime.require(server).ensureOwned(new UUID(31, i + 1));
                var key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id));
                var level = FactoryRuntime.loader(server).load(key).orElseThrow();
                FactoryChunkPins.TICKETS.forceChunk(level, BlockPos.ZERO, 0, 0, true, true);
                level.getChunkAt(pos);
                levels.add(level);
            }
        }
        if (tick == 39) {
            // A forced chunk can still be waiting for entity data. Vanilla gates scheduled ticks on both.
            long ready = levels.stream().filter(level -> level.areEntitiesLoaded(chunk)
                    && level.getChunkSource().isPositionTicking(chunk)).count();
            if (ready != levels.size()) {
                if (++warmup > 600) {
                    throw new AssertionError("Only " + ready + " chunks ready for scheduled ticks");
                }
                tick--;
                return;
            }
            System.out.println("VOXEL_READY levels=" + ready + " extraTicks=" + warmup);
        }
        if (tick == 42 || tick == 46 || tick == 56) {
            for (var level : levels) {
                var lamp = level.getBlockState(pos);
                if (!lamp.is(Blocks.REDSTONE_LAMP) || lamp.getValue(BlockStateProperties.LIT) != (tick < 56)) {
                    throw new AssertionError("Unexpected lamp state at " + tick + " in " + level.dimension() + " " + lamp);
                }
                if (tick != 42 && level.getBlockTicks().hasScheduledTick(pos, Blocks.REDSTONE_LAMP) != (tick == 46)) {
                    throw new AssertionError("Unexpected pending lamp update at " + tick + " in " + level.dimension());
                }
            }
            System.out.println("VOXEL_LAMPS tick=" + tick + " levels=" + levels.size());
        }
        if (tick == 57) {
            PhysicsProbe.reference(levels.size());
        }
        if (tick == 59) {
            PhysicsProbe.report();
        }
        if (tick == 61) {
            StepIsolationProbe.prepare(levels.get(1));
        }
        if (tick == 62) {
            StepIsolationProbe.verify(levels.get(2));
            MaterialReloadProbe.verify(levels);
        }
        if (tick == 63) {
            AddonProbe.check(levels.getFirst());
            AddonProbe.checkSave(levels.getFirst());
        }
        boolean shells = net.neoforged.fml.ModList.get().isLoaded("createbigcannons");
        if (tick == 64 && shells) {
            AddonProbe.prepareDrop(levels.getFirst());
        }
        if (tick == 70) {
            PhysicsProbe.verify(levels.size());
            if (shells) {
                AddonProbe.verifyDrop(levels.getFirst(), false);
            }
            PhysicsProbe.verifyWheel(levels.getFirst());
        }
        if (tick == (shells ? 150 : 70)) {
            if (shells) {
                AddonProbe.verifyDrop(levels.getFirst(), true);
            }
            if (threads.size() < 2 || checked.get() != levels.size() * states.size()) {
                throw new AssertionError("Missing parallel checks: " + threads.size() + " " + checked.get());
            }
            System.out.println("VOXEL_PASS threads=" + threads.size() + " checks=" + checked + " lamps=" + levels.size());
            server.halt(false);
        }
    }

    @SubscribeEvent
    public static void world(LevelTickEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !levels.contains(level) || tick < 40 || tick > 60) {
            return;
        }
        if (tick == 40) {
            level.setBlockAndUpdate(pos, Blocks.REDSTONE_LAMP.defaultBlockState());
            level.setBlockAndUpdate(pos.below(), Blocks.REDSTONE_BLOCK.defaultBlockState());
            return;
        }
        if (tick == 44) {
            level.setBlockAndUpdate(pos.below(), Blocks.AIR.defaultBlockState());
            return;
        }
        if (tick == 58) {
            PhysicsProbe.exercise(level, levels.indexOf(level) + 1);
        }
        if (tick != 60) {
            return;
        }
        if (!DimensionTickCoordinator.isParallelThread()) {
            throw new AssertionError("not a worker");
        }
        threads.add(Thread.currentThread().threadId());
        int offset = states.size() * levels.indexOf(level) / levels.size();
        for (int i = 0; i < states.size(); i++) {
            var s = states.get((i + offset) % states.size());
            PhysicsProbe.checkCenter(level, s);
            boolean full = VoxelNeighborhoodState.isFullBlock(level, pos, s);
            boolean solid = VoxelNeighborhoodState.isSolid(level, pos, s);
            if (full != (!s.isAir() && s.isCollisionShapeFullBlock(level, BlockPos.ZERO))
                    || solid != (!s.isAir() && (s.is(Blocks.MOVING_PISTON) || !s.getCollisionShape(level, BlockPos.ZERO).isEmpty()))) {
                throw new AssertionError("wrong collision result " + s);
            }
        }
        checked.addAndGet(states.size());
    }
}
