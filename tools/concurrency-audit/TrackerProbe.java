package probe;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** ServerWarashi samples the thread passed to activate. Other level threads must not publish to its stack. */
@EventBusSubscriber(modid = "flush_probe")
public final class TrackerProbe {
    private static Class<?> tracker;
    private static int tick;
    private static final AtomicInteger workers = new AtomicInteger();
    private static final AtomicInteger accepted = new AtomicInteger();

    @SubscribeEvent
    public static void pre(ServerTickEvent.Pre event) throws Exception {
        if (++tick == 34 && ModList.get().isLoaded("serverwarashi")) {
            tracker = Class.forName("com.moepus.serverwarashi.common.modules.performance.sampling.PerfWorkTracker");
            tracker.getMethod("activate", Thread.class).invoke(null, Thread.currentThread());
        }
    }

    @SubscribeEvent
    public static void level(LevelTickEvent.Pre event) throws Exception {
        if (tick != 34 || tracker == null || !(event.getLevel() instanceof ServerLevel level)
                || !DimensionTickCoordinator.isParallelThread() || !level.dimension().location().getPath().startsWith("factory/")) {
            return;
        }
        workers.incrementAndGet();
        if (Boolean.TRUE.equals(tracker.getMethod("enterHandler").invoke(null))) {
            accepted.incrementAndGet();
            var type = Class.forName("com.moepus.serverwarashi.common.modules.performance.sampling.TickType");
            tracker.getMethod("exit", type).invoke(null, type.getField("HANDLER").get(null));
        }
    }

    @SubscribeEvent
    public static void post(ServerTickEvent.Post event) throws Exception {
        if (tick == 34 && tracker != null) {
            boolean main = Boolean.TRUE.equals(tracker.getMethod("enterHandler").invoke(null));
            tracker.getMethod("deactivate").invoke(null);
            boolean pass = main && workers.get() == 10 && accepted.get() == 0;
            System.out.println("TRACKER_" + (pass ? "PASS" : "FAIL") + " workers=" + workers
                + " writes=" + accepted + " main=" + main);
        }
    }
}
