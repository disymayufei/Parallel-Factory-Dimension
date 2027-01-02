package clock;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/** Simulate logout and respawn in a different world while a worker owns the ship's tracker. */
final class TrackingPurgeProbe {
    static void verify(ServerLevel level) throws Exception {
        var server = level.getServer();
        var purger = Class.forName("com.moepus.sablebettertps.tracking.PlayerTrackingPurger");
        var logout = purger.getMethod("purgeAcrossServer", MinecraftServer.class, UUID.class);
        var respawn = purger.getMethod("purgeOtherLevels", MinecraftServer.class, ServerLevel.class, UUID.class);
        var first = new UUID(73, 1);
        var second = new UUID(73, 2);
        var held = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var worker = DimensionTickCoordinator.submitIdleLevel(level, () -> {
            var ship = (ServerSubLevel)SubLevelContainer.getContainer(level).getAllSubLevels().getFirst();
            var trackers = ship.getTrackingPlayers();
            trackers.add(first);
            trackers.add(second);
            held.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new AssertionError("server blocked on unrelated tracker");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
            return trackers.contains(first) && trackers.contains(second);
        });
        try {
            if (!held.await(5, TimeUnit.SECONDS) || !IndependentFactories.busy(level)) {
                throw new AssertionError("tracking overlap not exercised");
            }
            logout.invoke(null, server, first);
            respawn.invoke(null, server, server.overworld(), second);
        } finally {
            release.countDown();
        }
        boolean untouched = IndependentFactories.await(worker);
        IndependentFactories.acquire(level);
        // Run the same handoff queue as ServerLevel.tick, before Sable can prune either UUID itself.
        DimensionTickCoordinator.drain(level);
        var ship = (ServerSubLevel)SubLevelContainer.getContainer(level).getAllSubLevels().getFirst();
        var trackers = ship.getTrackingPlayers();
        boolean removed = !trackers.contains(first) && !trackers.contains(second);
        ClockProbe.log("OCCUPIED PURGE untouched=" + untouched + " removed=" + removed);
        if (!untouched || !removed) {
            throw new AssertionError("tracking purge crossed world ownership or failed to run");
        }
    }
}
