package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.core.SableStepChanges;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;

/** Move a running factory between all three paths with a pending effect from its previous tick. */
final class PhysicsResumeProbe {
    private static int updates, effects, late, background, joined, foreground;
    private static volatile boolean running;

    static void before(Object world) {
        if (!running || world != slow) {
            return;
        }
        if (updates != effects) {
            late++;
        }
        var server = slow.getServer();
        if (IndependentFactories.independentWorker()) {
            background++;
        } else if (server.isSameThread()) {
            foreground++;
        } else {
            joined++;
        }
        int expected = ++updates;
        SableStepChanges.step(slow, () -> {
            if (!SableStepChanges.enqueueWorldEffect(slow, () -> {
                if (!server.isSameThread() || ++effects != expected) {
                    throw new AssertionError("effect delivered out of order");
                }
            })) {
                throw new AssertionError("missing physics step");
            }
        });
    }

    static void tick(MinecraftServer server) throws java.io.IOException {
        if (ticks == 8) {
            slow = load(server, FactoryRuntime.require(server).ensureOwned(new UUID(23, 2)));
        }
        if (ticks < 30) {
            return;
        }
        if (ticks == 30) {
            IndependentFactories.quiesce(server);
            running = true;
        }
        // Simulate a world being pinned to the server or returning to joined scheduling.
        DimParallelConfig.mainThreadDimensions = ticks % 8 == 1 ? Set.of(slow.dimension().location()) : Set.of();
        DimParallelConfig.independentFactoryTicks = ticks % 8 != 5;
        if (ticks == 112) {
            IndependentFactories.beforeSave(server);
            running = false;
            log("RESUME updates=" + updates + " effects=" + effects + " late=" + late
                + " factory=" + background + " joined=" + joined + " main=" + foreground);
            if (late != 0 || updates != effects || background < 10 || joined < 5 || foreground < 5) {
                throw new AssertionError("handoff timing");
            }
            log("RESUME PASS");
            log("DONE");
            server.halt(false);
        }
    }
}
