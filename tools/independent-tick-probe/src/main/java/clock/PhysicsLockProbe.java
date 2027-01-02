package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** Bound the wait even on a broken build. The worker can cancel its own request and release Sable. */
public final class PhysicsLockProbe {
    private static volatile boolean independentDone, joinedDone;
    private static volatile int failures;

    public static void attempt() {
        var level = DimensionTickCoordinator.getCurrentDimension();
        if (level != null && level == PhysicsSwitchProbe.empty) PhysicsSwitchProbe.attempts.incrementAndGet();
        if (level != null && level == PhysicsSwitchProbe.legacy) PhysicsSwitchProbe.legacyAttempts.incrementAndGet();
    }

    public static void underLock(Level world) {
        PhysicsSwitchProbe.enter(world);
        if (!mode.equals("managed-physics-lock") || ticks < 32 || !(world instanceof ServerLevel level)) {
            return;
        }
        boolean factory = level == slow;
        if (factory ? independentDone : !independentDone || joinedDone || level.dimension() != Level.NETHER) {
            return;
        }
        if (!DimensionTickCoordinator.isSimulatingOnWorker() || factory != IndependentFactories.independentWorker()) {
            throw new AssertionError("unexpected worker " + level);
        }
        var server = level.getServer();
        var owner = server.getRunningThread();
        String context = factory ? "independent" : "joined";
        long until = System.nanoTime() + 4_000 * MS;
        boolean waiting = false;
        while (!waiting && System.nanoTime() < until) {
            for (var frame : owner.getStackTrace()) {
                if (factory ? frame.getMethodName().contains("serializeSableTick")
                        : frame.getClassName().endsWith(".DimensionWorkSchedule") && frame.getMethodName().equals("await")) {
                    waiting = true;
                    break;
                }
            }
            if (!waiting) {
                LockSupport.parkNanos(MS);
            }
        }
        if (!waiting) {
            throw new AssertionError("missed server wait " + context);
        }
        var task = new FutureTask<>(() -> Thread.currentThread() == owner);
        long started = System.nanoTime();
        server.execute(task);
        try {
            if (!task.get(2, TimeUnit.SECONDS)) {
                throw new AssertionError("wrong callback thread");
            }
            double wait = (System.nanoTime() - started) / 1e6;
            var replies = new AtomicInteger();
            for (int i = 0; i < 12; i++) {
                server.executeBlocking(() -> {
                    if (Thread.currentThread() != owner) {
                        throw new AssertionError("executeBlocking on worker");
                    }
                    IndependentFactories.acquire(level);
                    replies.incrementAndGet();
                });
                if (!server.submit(() -> Thread.currentThread() == owner).get(2, TimeUnit.SECONDS)) {
                    throw new AssertionError("submit on worker");
                }
            }
            if (replies.get() != 12) {
                throw new AssertionError("missing or duplicate responses");
            }
            log("LOCK callback=" + context + " ms=" + wait + " blocking=12 submitted=12");
        } catch (TimeoutException blocked) {
            task.cancel(false);
            failures++;
            log("LOCK TIMEOUT " + context + " server=" + java.util.Arrays.toString(owner.getStackTrace()));
        } catch (Exception error) {
            throw new AssertionError(error);
        }
        if (factory) {
            independentDone = true;
        } else {
            joinedDone = true;
        }
    }

    static void tick(MinecraftServer server) throws java.io.IOException {
        if (ticks == 8) {
            if (IndependentFactories.enabled()) {
                slow = load(server, FactoryRuntime.require(server).ensureOwned(new UUID(23, 1)));
            } else {
                independentDone = true;
            }
        }
        if (joinedDone || ticks > 110) {
            IndependentFactories.beforeSave(server);
            if (!independentDone || !joinedDone || failures != 0) {
                throw new AssertionError("physics lock timeouts=" + failures);
            }
            log("LOCK PASS");
            log("DONE");
            server.halt(false);
        }
    }
}
