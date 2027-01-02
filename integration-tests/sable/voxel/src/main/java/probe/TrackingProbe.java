package probe;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.server.level.ServerLevel;

/** No player has this ID. Exercise both a removal broadcast and a stale tracker cleanup. */
public final class TrackingProbe {
    private static final UUID departed = new UUID(31, 2026);
    private static final AtomicInteger globalReads = new AtomicInteger();

    public static void lookup(UUID id) {
        if (departed.equals(id) && DimensionTickCoordinator.isParallelThread()) {
            globalReads.incrementAndGet();
        }
    }

    static void verify(ServerLevel level, ServerSubLevel ship) {
        DimensionTickCoordinator.onIdleLevel(level, () -> {
            if (!DimensionTickCoordinator.isParallelThread()) {
                throw new AssertionError("tracking outside a dimension worker");
            }
            var container = (ServerSubLevelContainer)SubLevelContainer.getContainer(level);
            var tracking = container.trackingSystem();
            // Finish initial registration before simulating a player leaving an existing ship.
            tracking.tick(container);
            ship.getTrackingPlayers().add(departed);
            tracking.serverWidePlayerSink(ship).sendPacket(new ClientboundSetTimePacket(1, 1, true));
            var chunk = ship.getPlot().getCenterChunk();
            if (container.getPlot(chunk) != ship.getPlot() || !container.getPlayersTracking(chunk).isEmpty()) {
                throw new AssertionError("stale plot chunk recipient");
            }
            tracking.tick(container);
            return null;
        });
        boolean stale = ship.getTrackingPlayers().contains(departed);
        System.out.println("TRACKING_CHECK globalReads=" + globalReads + " stale=" + stale);
        if (stale || globalReads.get() != 0) {
            throw new AssertionError("Sable tracking used the global player map or retained a stale tracker");
        }
    }
}
