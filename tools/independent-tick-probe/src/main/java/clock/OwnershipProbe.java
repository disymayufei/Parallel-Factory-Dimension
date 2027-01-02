package clock;

import static clock.ClockProbe.*;
import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.CreateLogisticsRoutes;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

final class OwnershipProbe {
    static volatile ServerLevel factory;
    static final Object source = new Object(), destination = new Object();
    static int beforeLink;
    static final AtomicInteger ordinaryWorkers = new AtomicInteger(), factoryWorkers = new AtomicInteger();

    static void observe(Level level) {
        if (level instanceof ServerLevel world && Thread.currentThread() != world.getServer().getRunningThread()) {
            if (world == factory) factoryWorkers.incrementAndGet();
            if (world.dimension() == Level.NETHER) ordinaryWorkers.incrementAndGet();
        }
    }

    static boolean waitFor(CountDownLatch signal, int ms) {
        try {
            return signal.await(ms, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    static boolean overlap(ServerLevel level) {
        var started = new CountDownLatch(1);
        var second = new CountDownLatch(1);
        var first = DimensionTickCoordinator.submitIdleLevel(level, () -> {
            started.countDown();
            return waitFor(second, 300);
        });
        if (!waitFor(started, 3000)) throw new AssertionError("idle job not started");
        var next = DimensionTickCoordinator.submitIdleLevel(level, () -> {
            second.countDown();
            return true;
        });
        IndependentFactories.await(next);
        IndependentFactories.acquire(level);
        return first.join();
    }

    static void tick(MinecraftServer server) throws Exception {
        if (ticks == 8) factory = load(server, FactoryRuntime.require(server).ensureOwned(new UUID(20, 1)));
        if (mode.equals("isolated-ownership")) {
            if (ticks == 32) {
                beforeLink = factoryWorkers.get();
                var network = UUID.randomUUID();
                CreateLogisticsRoutes.LOADED.update(source, server.getLevel(Level.NETHER), network, true);
                CreateLogisticsRoutes.LOADED.update(destination, factory, network, false);
            }
            if (ticks == 48) {
                if (beforeLink < 5 || beforeLink != factoryWorkers.get()) throw new AssertionError("shared route on worker");
                CreateLogisticsRoutes.LOADED.remove(source);
                CreateLogisticsRoutes.LOADED.remove(destination);
            }
        } else if (ticks == 59) {
            IndependentFactories.quiesce(server);
            var read = DimensionTickCoordinator.submitIdleLevel(factory, () -> true);
            if (!IndependentFactories.pendingUnloadWork(factory)) throw new AssertionError("missing unload protection");
            IndependentFactories.await(read);
            IndependentFactories.acquire(factory);
        }
        if (ticks != 60) return;
        IndependentFactories.quiesce(server);
        var nether = server.getLevel(Level.NETHER);
        if (mode.equals("isolated-ownership")) {
            if (IndependentFactories.enabled() || ordinaryWorkers.get() != 0 || factoryWorkers.get() <= beforeLink)
                throw new AssertionError("incorrect isolated schedule");
            for (var world : java.util.List.of(nether, factory)) {
                if (DimensionTickCoordinator.submitIdleLevel(world, Thread::currentThread).getNow(null) != Thread.currentThread())
                    throw new AssertionError("isolated read escaped");
            }
            log("OWNERSHIP isolated=true factoryWorkers="+factoryWorkers+" ordinaryWorkers="+ordinaryWorkers+" sharedOnOwner=true");
        } else {
            if (IndependentFactories.pendingUnloadWork(factory)) throw new AssertionError("unload blocked across rounds");
            boolean ordinary = overlap(nether), owned = overlap(factory);
            var started = new CountDownLatch(1);
            var released = new AtomicBoolean();
            var read = DimensionTickCoordinator.submitIdleLevel(nether, () -> {
                started.countDown();
                java.util.concurrent.locks.LockSupport.parkNanos(150 * MS);
                released.set(true);
                return true;
            });
            if (!waitFor(started, 3000)) throw new AssertionError("missing read");
            read.cancel(false);
            IndependentFactories.beforeSave(server);
            boolean early = !released.get();
            log("OWNERSHIP ordinaryOverlap="+ordinary+" factoryOverlap="+owned+" earlySave="+early);
            if (ordinary || owned || early) throw new AssertionError("world ownership lost");
        }
        log("DONE");
        server.halt(false);
    }
}
