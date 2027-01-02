package probe;

import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import com.sun.jna.ptr.LongByReference;
import dev.khloeleclair.create.additionallogistics.common.content.kinetics.lazy.base.AbstractLowEntityKineticBlockEntity;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import static probe.TickBench.check;
import static dev.khloeleclair.create.additionallogistics.common.content.kinetics.lazy.base.AbstractLowEntityKineticBlockEntity.markDirty;
import static dev.khloeleclair.create.additionallogistics.common.content.kinetics.lazy.base.AbstractLowEntityKineticBlockEntity.updateDirty;
import static dev.khloeleclair.create.additionallogistics.common.content.kinetics.lazy.base.AbstractLowEntityKineticBlockEntity.walkBlocks;

/** Runs only in a fresh disposable test server, before any factory is submitted. */
public final class KineticCheck {
    private static final BlockPos POS = new BlockPos(1605, 68, 1606);
    private static final int LENGTH = 240, WARM = 800, SAMPLES = 4800;
    private static Runnable between;
    private static List<Level> visits;

    public static void record(Level level, BlockPos pos) {
        if (visits != null && pos.equals(POS)) {
            visits.add(level);
        }
    }

    public static void interleave() {
        var action = between;
        if (action != null) {
            between = null;
            action.run();
        }
    }

    private static Set<?> dirty() throws ReflectiveOperationException {
        var f = AbstractLowEntityKineticBlockEntity.class.getDeclaredField("dirtyPositions");
        f.setAccessible(true);
        return (Set<?>) f.get(null);
    }

    private static ServerLevel factory(MinecraftServer server, int i) throws java.io.IOException {
        String id = FactoryRuntime.require(server).ensureOwned(new UUID(0xFA001234L, i + 20));
        var key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id));
        return FactoryRuntime.loader(server).load(key).orElseThrow();
    }

    private static void put(ServerLevel level, BlockPos pos, Direction.Axis axis) {
        var shaft = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("createadditionallogistics:lazy_shaft"));
        var state = shaft.defaultBlockState().setValue(BlockStateProperties.AXIS, axis);
        level.getChunkAt(pos);
        level.setBlock(pos, state, 18);
        check(level.getBlockState(pos).getBlock() == shaft, "shaft missing");
    }

    private static void verifyDrain(MinecraftServer server, boolean baseline) throws Exception {
        var a = factory(server, 0);
        var b = factory(server, 1);
        for (var w : List.of(a, b)) {
            put(w, POS, Direction.Axis.X);
            put(w, POS.east(), Direction.Axis.X);
            check(walkBlocks(w, POS).visited().contains(POS.east()), "shaft disconnected");
        }
        dirty().clear();
        visits = new ArrayList<>();
        markDirty(a, POS);
        markDirty(a, POS);
        markDirty(b, POS);
        check(dirty().size() == 2, "invalid queue");
        updateDirty();
        int samePosition = visits.size();
        check(samePosition == (baseline ? 1 : 2), "worlds sharing a position " + visits);
        if (!baseline) {
            check(visits.containsAll(List.of(a, b)), "world not processed");
        }
        dirty().clear();
        visits.clear();
        markDirty(a, POS);
        try (var worker = Executors.newSingleThreadExecutor()) {
            between = () -> {
                try {
                    // Only queue the immutable position. No chunk reads on this worker.
                    worker.submit(() -> markDirty(b, POS)).get(10, TimeUnit.SECONDS);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            };
            updateDirty();
            check(between == null && visits.equals(List.of(a)), "interleave not observed");
            int queued = dirty().size();
            updateDirty();
            check(queued == (baseline ? 0 : 1) && visits.size() == (baseline ? 1 : 2), "handoff " + queued);
            if (!baseline) {
                check(visits.get(1) == b, "wrong handoff world");
            }
            System.out.println("PROBE_KINETIC_QUEUE baseline=" + baseline + " simultaneous=" + samePosition
                + " late=" + queued);
        } finally {
            between = null;
            visits = null;
        }
    }

    private static void matrix(ServerLevel level) {
        var start = POS.west(8);
        var all = Direction.values();
        int types = 0;
        int checks = 0;
        for (var key : BuiltInRegistries.BLOCK.keySet()) {
            if (!key.getNamespace().equals("createadditionallogistics")
                    || !key.getPath().matches("(?:.*_encased_)?lazy_(?:shaft|cogwheel|large_cogwheel)")) {
                continue;
            }
            var block = BuiltInRegistries.BLOCK.get(key);
            types++;
            for (var axis : Direction.Axis.values()) {
                var state = block.defaultBlockState().setValue(BlockStateProperties.AXIS, axis);
                level.getChunkAt(start);
                level.setBlock(start, state, 18);
                for (var face : all) {
                    var neighbor = start.relative(face);
                    level.getChunkAt(neighbor);
                    level.setBlock(neighbor, state, 18);
                }
                var expected = new java.util.HashSet<BlockPos>();
                expected.add(start);
                for (var face : all) {
                    if (face.getAxis() == axis) {
                        expected.add(start.relative(face));
                    }
                }
                var walk = walkBlocks(level, start);
                check(walk.visited().equals(expected), "wrong adjacency " + key + " " + axis + ": " + walk.visited());
                check(expected.containsAll(walk.entities().keySet()), "incorrect endpoints " + key);
                checks++;
            }
        }
        check(types == 18, "unexpected lazy block registry " + types);
        var bend = POS.north(6);
        var blue = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("createadditionallogistics:blue_flexible_shaft"));
        var red = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("createadditionallogistics:red_flexible_shaft"));
        var elbow = bend.east();
        var rise = elbow.above();
        var end = rise.north();
        for (var pos : List.of(bend, elbow, rise, end)) {
            level.getChunkAt(pos);
            level.setBlock(pos, blue.defaultBlockState(), 18);
        }
        level.setBlock(bend.south(), red.defaultBlockState(), 18);
        check(walkBlocks(level, bend).visited().equals(Set.of(bend, elbow, rise, end)), "axis turn or colour mismatch");
        int fanOut = 0;
        for (var key : BuiltInRegistries.BLOCK.keySet()) {
            if (!key.getNamespace().equals("createadditionallogistics") || !key.getPath().endsWith("flexible_shaft")) {
                continue;
            }
            var state = BuiltInRegistries.BLOCK.get(key).defaultBlockState();
            level.setBlock(start, state, 18);
            for (var face : all) {
                level.setBlock(start.relative(face), state, 18);
            }
            check(walkBlocks(level, start).visited().size() == 7, "not all six directions " + key);
            fanOut++;
        }
        check(fanOut > 16, "no encased flexible shafts covered");
        System.out.println("PROBE_KINETIC_MATRIX axisChecks=" + checks + " types=" + types + " sixFaces=" + fanOut
            + " turns=true colours=true");
    }

    private static void traverse(ServerLevel level) {
        for (int i = 0; i < LENGTH; i++) {
            put(level, POS.east(i), Direction.Axis.X);
        }
        for (var axis : Direction.Axis.values()) {
            var start = POS.south(5 + 3 * axis.ordinal());
            var direction = Direction.get(Direction.AxisDirection.POSITIVE, axis);
            put(level, start, axis);
            put(level, start.relative(direction), axis);
            check(walkBlocks(level, start).visited().equals(Set.of(start, start.relative(direction))), "axis " + axis);
        }
        var side = POS.east(3).south();
        put(level, side, Direction.Axis.Z);
        check(!walkBlocks(level, POS).visited().contains(side), "perpendicular link");
        check(walkBlocks(level, POS).visited().size() == LENGTH, "bad traversal length");
        int mid = LENGTH / 2;
        var gap = POS.east(mid);
        level.setBlock(gap, Blocks.AIR.defaultBlockState(), 18);
        check(walkBlocks(level, POS).visited().size() == mid, "broken shaft");
        put(level, gap, Direction.Axis.X);
        var expected = walkBlocks(level, POS);
        check(expected.visited().size() == LENGTH && expected.visited().contains(POS.east(LENGTH - 1)), "not restored");
        var keys = List.copyOf(expected.entities().navigableKeySet());
        long[] ns = new long[SAMPLES];
        long[] cpu = new long[SAMPLES];
        long bytes = 0;
        var ref = new LongByReference();
        for (int i = -WARM; i < SAMPLES; i++) {
            long alloc = TickBench.allocated();
            long start = TickBench.cycles(ref);
            long now = System.nanoTime();
            var result = walkBlocks(level, POS);
            long duration = System.nanoTime() - now;
            long cycles = TickBench.cycles(ref) - start;
            long used = TickBench.allocated() - alloc;
            if (i >= 0) {
                bytes += used;
                ns[i] = duration;
                cpu[i] = cycles;
            }
            check(result.visited().equals(expected.visited())
                && keys.equals(List.copyOf(result.entities().navigableKeySet())), "walk diverged");
        }
        Arrays.sort(ns);
        System.out.println("PROBE_KINETIC_SWEEP length=" + LENGTH + " samples=" + SAMPLES + " endpoints=" + keys.size()
            + " positions=" + expected.visited().hashCode() + " keys=" + keys.hashCode()
            + " mean=" + Arrays.stream(ns).average().orElseThrow() + " median=" + ns[SAMPLES / 2]
            + " cycles=" + Arrays.stream(cpu).average().orElseThrow() + " bytes=" + bytes / SAMPLES);
    }

    static void run(MinecraftServer server, boolean baseline) throws Exception {
        if (Boolean.getBoolean("probe.kineticMatrix")) {
            matrix(server.overworld());
            System.out.println("PROBE_PASS kinetic matrix");
            return;
        }
        verifyDrain(server, baseline);
        traverse(server.overworld());
        System.out.println("PROBE_PASS kinetic baseline=" + baseline + " XYZ, perpendicular, split, rejoin");
    }
}
