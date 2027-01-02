package clock;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** A bounded stand-in for mods that wait for server work during a physics tick. */
public final class PhysicsCalls {
    private static final boolean enabled = "disposable".equals(System.getProperty("clock.probe"))
        && Files.isRegularFile(Path.of(".solver-test-marker")) && Files.isRegularFile(Path.of(".test-calls"));
    private static final AtomicBoolean physics = new AtomicBoolean();
    private static final AtomicBoolean joined = new AtomicBoolean();
    private static final AtomicInteger completed = new AtomicInteger();
    private static final AtomicInteger timeouts = new AtomicInteger();
    private static volatile long foreground;

    public static void before(Object world) {
        if (!enabled || !(world instanceof ServerLevel level)) {
            return;
        }
        if (level.dimension() == Level.OVERWORLD) {
            foreground++;
        }
        if (ClockProbe.ticks >= 170 && level.dimension() == Level.NETHER
                && DimensionTickCoordinator.isParallelThread() && joined.compareAndSet(false, true)) {
            request(level, "joined");
        }
    }

    public static void duringPhysics(ServerLevel level) {
        if (!enabled || ClockProbe.ticks < 125 || level != ClockProbe.fast
                || !IndependentFactories.independentWorker() || !physics.compareAndSet(false, true)) {
            return;
        }
        // The server has passed its initial callback drain when the next overworld tick starts.
        long round = foreground;
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(350);
        while (round == foreground && System.nanoTime() < end) {
            LockSupport.parkNanos(100_000);
        }
        request(level, "physics");
    }

    private static void request(ServerLevel level, String name) {
        var server = level.getServer();
        var owner = server.getRunningThread();
        var call = new FutureTask<>(() -> {
            if (Thread.currentThread() != owner) {
                throw new AssertionError("callback must run on server");
            }
            completed.incrementAndGet();
            return 47;
        });
        server.execute(call);
        try {
            if (call.get(1500, TimeUnit.MILLISECONDS) != 47) {
                throw new AssertionError("callback result");
            }
            ClockProbe.log("PHYSICS_CALL " + name + " completed");
        } catch (TimeoutException timeout) {
            timeouts.incrementAndGet();
            ClockProbe.log("PHYSICS_CALL " + name + " timeout owner=" + owner.getState());
            Arrays.stream(owner.getStackTrace()).limit(20).forEach(s -> ClockProbe.log("OWNER " + s));
            Arrays.stream(Thread.currentThread().getStackTrace()).limit(20).forEach(s -> ClockProbe.log("WORKER " + s));
            call.cancel(false);
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    public static void verify() {
        if (enabled) {
            ClockProbe.log("PHYSICS_CALL completed=" + completed + " timeouts=" + timeouts);
            if (completed.get() != 2 || timeouts.get() != 0) {
                throw new AssertionError("missed or blocked server callback");
            }
        }
    }
}
