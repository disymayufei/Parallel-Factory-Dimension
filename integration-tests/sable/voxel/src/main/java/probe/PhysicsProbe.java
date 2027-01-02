package probe;

import dev.ryanhcode.sable.api.block.BlockEntitySubLevelReactionWheel;
import dev.ryanhcode.sable.api.physics.mass.MassTracker;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.physics.ReactionWheelManager;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.physics.floating_block.FloatingBlockData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer;
import dev.ryanhcode.sable.util.SableMathUtils;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Separate trackers and immutable inputs on each worker. Only Sable's scratch space can be shared. */
final class PhysicsProbe {
    private static final int RUNS = 20_000;
    private static final AtomicInteger runs = new AtomicInteger();
    private static final AtomicInteger inertia = new AtomicInteger();
    private static final AtomicInteger floating = new AtomicInteger();
    private static final AtomicInteger angular = new AtomicInteger();
    private static final AtomicInteger product = new AtomicInteger();
    private static Vector3d[] rotations;

    static void reference(int count) {
        rotations = new Vector3d[count + 1];
        for (int id = 1; id <= count; id++) {
            rotations[id] = SableMathUtils.getAngularVelocity(new Quaterniond(),
                new Quaterniond().rotationX(id * 0.125), new Vector3d());
        }
    }

    private static final class Cluster extends FloatingBlockData {
        Matrix3d sample(Vector3d position, double scale) {
            addFloatingBlock(new Vector3d(), scale);
            addFloatingBlock(position, scale);
            return outerProduct;
        }
    }

    static void exercise(ServerLevel level, int id) {
        var a = new Vector3d(id, -2 * id, 3 * id);
        var matrix = new Matrix3d().scale(id);
        var expected = new Matrix3d().scale(2 * id);
        SableMathUtils.fmaOuterProduct(a, a, 3 * id, expected);
        var rotation = new Quaterniond().rotationX(id * 0.125);
        var identity = new Quaterniond();
        var velocity = new Vector3d();
        var custom = new Vec3(1, 2, 3);
        int badMass = 0, badCluster = 0, badRotation = 0, badProduct = 0;
        for (int i = 0; i < RUNS; i++) {
            var tracker = new MassTracker();
            boolean cube = (i & 1) == 0;
            tracker.addBlockMass(level, Blocks.STONE.defaultBlockState(), BlockPos.ZERO, 6 * id, cube ? null : custom);
            var tensor = tracker.getInertiaTensor();
            if (tensor.m00() != (cube ? id : 6 * id) || tensor.m11() != (cube ? id : 12 * id)
                    || tensor.m22() != (cube ? id : 18 * id)) {
                badMass++;
            }
            if (!new Cluster().sample(a, 6 * id).equals(expected, 1e-9)) {
                badCluster++;
            }
            SableMathUtils.getAngularVelocity(identity, rotation, velocity);
            if (!velocity.equals(rotations[id], 1e-9)) {
                badRotation++;
            }
            if (SableMathUtils.multiplyInnerProduct(a, matrix, a) != 14 * id * id * id) {
                badProduct++;
            }
        }
        runs.addAndGet(RUNS);
        inertia.addAndGet(badMass);
        floating.addAndGet(badCluster);
        angular.addAndGet(badRotation);
        product.addAndGet(badProduct);
    }

    static void report() {
        System.out.println("PHYSICS_CHECK runs=" + runs + " errors inertia=" + inertia + " floating=" + floating
                + " angular=" + angular + " product=" + product);
    }

    static void verify(int count) throws ReflectiveOperationException {
        if (runs.get() != count * RUNS || inertia.get() + floating.get() + angular.get() + product.get() != 0) {
            throw new AssertionError("Parallel physics mismatch");
        }
        for (String name : new String[]{"DEFAULT_DIMENSION_PHYSICS_DATA", "DIMENSION_PHYSICS_DATA"}) {
            var field = DimensionPhysicsData.class.getDeclaredField(name);
            field.setAccessible(true);
            if (!(field.get(null) instanceof ConcurrentMap<?, ?>)) {
                throw new AssertionError("Unsafe dimension table " + name);
            }
        }
    }

    private record Wheel(double speed, Runnable nested) implements BlockEntitySubLevelReactionWheel {
        @Override public void sable$getAngularVelocity(Vector3d out) {
            out.set(speed, 0, 0);
            nested.run();
        }

        @Override public BlockState getBlockState() {
            return Blocks.IRON_BLOCK.defaultBlockState();
        }
    }

    // A block callback can change a second wheel before the first one has applied its momentum.
    static void verifyWheel(ServerLevel level) throws ReflectiveOperationException {
        var source = level.getServer().createCommandSourceStack().withLevel(level);
        var commands = level.getServer().getCommands();
        var dispatcher = commands.getDispatcher();
        var usage = Arrays.stream(dispatcher.getAllUsage(dispatcher.getRoot().getChild("sable"), source, false))
            .filter(s -> s.contains("assemble area <from> <to>")).findFirst().orElseThrow();
        var pos = new BlockPos(7, 86, 7);
        level.setBlockAndUpdate(pos, Blocks.IRON_BLOCK.defaultBlockState());
        commands.performPrefixedCommand(source, "sable " + usage.replace("<from>", "7 86 7").replace("<to>", "7 86 7"));
        var ship = (ServerSubLevel)SubLevelContainer.getContainer(level).getAllSubLevels().iterator().next();
        var stored = SubLevelSerializer.toData(ship, List.of()).bounds();
        for (var box : List.of(ship.boundingBox(), stored)) {
            if (box.minX() != 7 || box.minY() != 86 || box.minZ() != 7
                    || box.maxX() != 8 || box.maxY() != 87 || box.maxZ() != 8) {
                throw new AssertionError("Unexpected bounds before first physics tick");
            }
        }
        System.out.println("PHYSICS_BOUNDS_PASS");
        var serial = new ReactionWheelManager(ship);
        var outer = new ReactionWheelManager(ship);
        var inner = new ReactionWheelManager(ship);
        serial.wheelChanged(pos, new Wheel(3, () -> {}), true);
        outer.wheelChanged(pos, new Wheel(3, () -> inner.wheelChanged(pos, new Wheel(11, () -> {}), true)), true);
        var momentum = ReactionWheelManager.class.getDeclaredField("previousAngularMomentum");
        momentum.setAccessible(true);
        var expected = (Vector3d)momentum.get(serial);
        if (!(expected.lengthSquared() > 0) || !expected.equals(momentum.get(outer))) {
            throw new AssertionError("Nested wheel changed outer momentum");
        }
        System.out.println("PHYSICS_WHEEL_PASS");
        TrackingProbe.verify(level, ship);
    }

    static void checkCenter(ServerLevel level, BlockState state) {
        var actual = MassTracker.BLOCK_CENTER_OF_MASS.apply(level, state);
        var shape = state.getCollisionShape(level, BlockPos.ZERO);
        var expected = state.isAir() || shape.isEmpty() || state.isCollisionShapeFullBlock(level, BlockPos.ZERO)
            ? new Vec3(0.5, 0.5, 0.5)
            : shape.bounds().intersect(new net.minecraft.world.phys.AABB(BlockPos.ZERO)).getCenter();
        if (actual == null || actual.x() != expected.x || actual.y() != expected.y || actual.z() != expected.z) {
            throw new AssertionError("Wrong center for " + state + ": " + actual + " expected " + expected);
        }
    }
}
