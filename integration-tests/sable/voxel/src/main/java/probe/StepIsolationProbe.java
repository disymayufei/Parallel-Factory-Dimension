package probe;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import dev.ryanhcode.sable.api.physics.object.box.BoxPhysicsObject;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import java.util.ArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import net.minecraft.ReportedException;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import org.joml.Vector3d;

/** In a joined test server the overworld runs before all secondary worlds. Borrow just one idle worker. */
public final class StepIsolationProbe {
    private static final BlockPos POS = new BlockPos(6, 69, 7);
    private static final RuntimeException injected = new IllegalStateException("intentional probe failure");
    private static volatile ServerLevel reader, failureTarget;
    private static Body retained;
    private static final Body[] contacts = new Body[8];
    private static boolean exercised;
    private static int immediate, deferred, wakeups, crossQueued, localQueued;

    private static final class Body extends BoxPhysicsObject {
        int wakes;
        Body(Pose3d pose) {
            super(pose, new Vector3d(0.3), 1.0);
        }

        @Override public void wakeUp() {
            super.wakeUp();
            wakes++;
        }
    }

    static void prepare(ServerLevel level) {
        reader = level;
    }

    private static int queued(SubLevelPhysicsSystem system) {
        try {
            var pipeline = system.getPipeline();
            var field = pipeline.getClass().getDeclaredField("queuedWakeUps");
            field.setAccessible(true);
            return ((java.util.Collection<?>)field.get(pipeline)).size();
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    public static void recordMass(ServerLevel level, BlockPos pos, boolean updateNow) {
        if (level == reader && POS.equals(pos)) {
            if (updateNow) {
                immediate++;
            } else {
                deferred++;
            }
        }
    }

    // Overlap Java callback threads inside a single physics step. The owner stays idle
    // until every writer returns, just as it does at the native step boundary.
    private static void parallelWakeups(SubLevelPhysicsSystem system, Body removed) {
        final int repeats = 1024;
        var pipeline = system.getPipeline();
        int before = queued(system);
        var ready = new CyclicBarrier(contacts.length);
        for (int i = 0; i < contacts.length; i++) {
            var pose = new Pose3d();
            pose.position().set(6.5, 109.5 + 8 * i, 7.5);
            contacts[i] = new Body(pose);
            system.addObject(contacts[i]);
        }
        var pool = Executors.newFixedThreadPool(contacts.length, Thread.ofPlatform().daemon(true).factory());
        var jobs = new ArrayList<Future<?>>();
        try {
            for (int i = 0; i < contacts.length; i++) {
                int y = 109 + 8 * i;
                jobs.add(pool.submit(() -> {
                    ready.await(5, TimeUnit.SECONDS);
                    system.wakeUpObjectsAt(6, y, 7);
                    ready.await(5, TimeUnit.SECONDS);
                    for (int j = 0; j < repeats; j++) {
                        pipeline.wakeUp(removed);
                    }
                    return null;
                }));
            }
            for (var job : jobs) {
                job.get(10, TimeUnit.SECONDS);
            }
        } catch (Exception failure) {
            throw new AssertionError("parallel wakeup callback failed", failure);
        } finally {
            pool.shutdownNow();
        }
        int count = queued(system) - before;
        System.out.println("STEP_CONTACTS queued=" + count + " expected=" + contacts.length * repeats);
        if (count != contacts.length * repeats) {
            throw new AssertionError("lost concurrent pipeline wakeups");
        }
    }

    public static void insideStep(ServerLevel writer) {
        if (writer == failureTarget) {
            throw injected;
        }
        var other = reader;
        if (other == null || writer != writer.getServer().overworld() || exercised) {
            return;
        }
        exercised = true;
        DimensionTickCoordinator.onIdleLevel(other, () -> {
            if (!DimensionTickCoordinator.isParallelThread() || !SubLevelPhysicsSystem.IN_PHYSICS_STEP
                    || SubLevelPhysicsSystem.getCurrentlySteppingSystem().getLevel() != writer) {
                throw new AssertionError("physics did not overlap");
            }
            var pose = new Pose3d();
            pose.position().set(6.5, 69.5, 7.5);
            var body = new Body(pose);
            var system = SubLevelPhysicsSystem.require(other);
            system.addObject(body);
            try {
                other.setBlockAndUpdate(POS, Blocks.IRON_BLOCK.defaultBlockState());
                system.wakeUpObjectsAt(POS.getX(), POS.getY(), POS.getZ());
                wakeups = body.wakes;
                int before = queued(system);
                system.getPipeline().wakeUp(body);
                crossQueued = queued(system) - before;
            } finally {
                system.removeObject(body);
            }
            System.out.println("STEP_EDIT immediate=" + immediate + " deferred=" + deferred + " liveWakeups=" + wakeups);
            return null;
        });
        reader = null;

        // Within the stepping world both wakeups must wait. One box disappears before replay.
        var pose = new Pose3d();
        pose.position().set(6.5, 89.5, 7.5);
        var local = SubLevelPhysicsSystem.require(writer);
        retained = new Body(pose);
        var removed = new Body(pose);
        local.addObject(retained);
        local.addObject(removed);
        local.wakeUpObjectsAt(6, 89, 7);
        int before = queued(local);
        local.getPipeline().wakeUp(removed);
        localQueued = queued(local) - before;
        if (retained.wakes != 0 || removed.wakes != 0) {
            throw new AssertionError("same-world wakeup ran during a step");
        }
        parallelWakeups(local, removed);
        local.removeObject(removed);
    }

    static void verify(ServerLevel level) throws ReflectiveOperationException {
        for (var name : new String[]{"IN_PHYSICS_STEP", "currentlySteppingSystem"}) {
            if (!java.lang.reflect.Modifier.isVolatile(SubLevelPhysicsSystem.class.getField(name).getModifiers())) {
                throw new AssertionError("unpublished Sable field " + name);
            }
        }
        if (retained == null || retained.wakes != 1) {
            throw new AssertionError("expected a single deferred wakeup of the live box");
        }
        var system = SubLevelPhysicsSystem.require(level.getServer().overworld());
        system.removeObject(retained);
        for (var contact : contacts) {
            if (contact.wakes != 1) {
                throw new AssertionError("lost or duplicate object wakeup " + contact.wakes);
            }
            system.removeObject(contact);
        }
        System.out.println("STEP_OBJECTS replayed=" + contacts.length);
        var previous = SubLevelPhysicsSystem.currentlySteppingSystem;
        boolean active = SubLevelPhysicsSystem.IN_PHYSICS_STEP;
        boolean restored;
        try {
            failureTarget = level;
            SubLevelContainer.getContainer(level).tick();
            throw new AssertionError("test exception swallowed");
        } catch (ReportedException expected) {
            if (expected.getReport().getException() != injected) {
                throw expected;
            }
            restored = active == SubLevelPhysicsSystem.IN_PHYSICS_STEP
                && previous == SubLevelPhysicsSystem.currentlySteppingSystem;
        } finally {
            failureTarget = null;
            SubLevelPhysicsSystem.currentlySteppingSystem = previous;
            SubLevelPhysicsSystem.IN_PHYSICS_STEP = active;
        }
        System.out.println("STEP_ISOLATION exercised=" + exercised + " immediate=" + immediate
            + " deferred=" + deferred + " wakeups=" + wakeups + " local=" + retained.wakes + " restored=" + restored
            + " crossQueued=" + crossQueued + " localQueued=" + localQueued);
        if (!exercised || immediate == 0 || deferred != 0 || wakeups == 0 || !restored
                || crossQueued != 0 || localQueued != 1) {
            throw new AssertionError("physics state crossed worlds or leaked after exception");
        }
    }
}
