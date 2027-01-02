package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** Observe a real server data reload at the point when Simulated starts traversing its definitions. */
public final class PhysicsReloadProbe {
    private static ServerLevel factory;
    private static volatile CountDownLatch reading;
    private static final CountDownLatch finished = new CountDownLatch(1);
    private static int applications;
    private static boolean overlap, gated;
    private static long resumedAt;

    public static void applying() {
        var gate = reading;
        if (gate == null) return;
        applications++;
        overlap = IndependentFactories.busy(factory);
        gated = !DimensionTickCoordinator.usesIdleWorker(factory);
        gate.countDown();
        if (overlap) {
            try {
                if (!finished.await(3, TimeUnit.SECONDS)) throw new AssertionError("reader timed out");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        }
    }

    private static void checkFailure(MinecraftServer server) {
        var abort = new IllegalStateException("controlled pack selection failure");
        try {
            server.reloadResources(new java.util.ArrayList<String>() {
                @Override public java.util.stream.Stream<String> stream() {
                    throw abort;
                }
            }).join();
            throw new AssertionError("reload failure was swallowed");
        } catch (java.util.concurrent.CompletionException failed) {
            if (failed.getCause() != abort) throw failed;
        }
        var work = DimensionTickCoordinator.submitIdleLevel(factory, DimensionTickCoordinator::isParallelThread);
        if (!IndependentFactories.await(work)) throw new AssertionError("idle work did not resume after failure");
        IndependentFactories.acquire(factory);
    }

    private static void checkNestedRequest(MinecraftServer server) {
        var selection = server.getPackRepository().getSelectedIds();
        var work = DimensionTickCoordinator.submitIdleLevel(factory, () -> {
            server.executeBlocking(() -> {
                var nested = server.reloadResources(selection);
                if (!nested.isCompletedExceptionally()) throw new AssertionError("unsafe nested reload");
                try {
                    nested.join();
                } catch (java.util.concurrent.CompletionException failure) {
                    if (!(failure.getCause() instanceof IllegalStateException)) throw failure;
                }
            });
            return DimensionTickCoordinator.isParallelThread();
        });
        if (!IndependentFactories.await(work)) throw new AssertionError("idle work did not resume after reload");
        IndependentFactories.acquire(factory);
    }

    static void tick(MinecraftServer server) throws Exception {
        if (ticks == 8) factory = load(server, FactoryRuntime.require(server).ensureOwned(new UUID(17, 153)));
        if (ticks == 72) {
            IndependentFactories.acquire(factory);
            if (factory.getGameTime() <= resumedAt) throw new AssertionError("factory did not resume");
            log("PHYSICS RELOAD_RESUME nestedRejected=true resumed=true");
            log("DONE");
            server.halt(false);
        }
        if (ticks != 60) return;
        IndependentFactories.acquire(factory);
        FactoryPhysics.assemble(server, factory);
        var data = Class.forName("dev.simulated_team.simulated.content.end_sea.EndSeaPhysicsData");
        var lookup = data.getMethod("of", Level.class);
        var initial = lookup.invoke(null, factory);
        if (initial == null) throw new AssertionError("missing factory physics fixture " + factory.dimension());
        checkFailure(server);
        if (lookup.invoke(null, factory) != initial) throw new AssertionError("changed data on failed pack selection");
        log("PHYSICS RELOAD_FAILURE preserved=true resumed=true");
        var started = new CountDownLatch(1);
        var gate = new CountDownLatch(1);
        reading = gate;
        var reader = DimensionTickCoordinator.submitIdleLevel(factory, () -> {
            try {
                started.countDown();
                gate.await(3, TimeUnit.SECONDS);
                return lookup.invoke(null, factory);
            } catch (Exception failure) {
                throw new AssertionError(failure);
            } finally {
                finished.countDown();
            }
        });
        try {
            if (!started.await(3, TimeUnit.SECONDS) || !IndependentFactories.busy(factory)) {
                throw new AssertionError("worker has not acquired factory");
            }
            var selection = server.getPackRepository().getSelectedIds();
            if (mode.endsWith("-async")) {
                var reload = CompletableFuture.supplyAsync(() -> server.reloadResources(selection))
                    .thenCompose(result -> result).orTimeout(20, TimeUnit.SECONDS);
                server.managedBlock(reload::isDone);
                reload.join();
            } else {
                server.reloadResources(selection).join();
            }
        } finally {
            reading = null;
            gate.countDown();
            IndependentFactories.acquire(factory);
        }
        var during = IndependentFactories.await(reader);
        var current = lookup.invoke(null, factory);
        log("PHYSICS RELOAD applies=" + applications + " overlap=" + overlap + " gated=" + gated
            + " during=" + initial.equals(during) + " after=" + initial.equals(current));
        if (applications != 1 || overlap || !gated || !initial.equals(during) || !initial.equals(current)) {
            throw new AssertionError("factory raced with resource reload");
        }
        checkNestedRequest(server);
        resumedAt = factory.getGameTime();
    }
}
