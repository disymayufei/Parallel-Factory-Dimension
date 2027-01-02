package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Eleven real forced factories, two background runners, one reserved worker. */
final class MixedLoad {
    private static final Map<ServerLevel, Sample> samples = new LinkedHashMap<>();
    private static final AtomicInteger concurrent = new AtomicInteger(), peak = new AtomicInteger();
    private static volatile boolean measuring;
    private static int start, stage;
    private static long startTime;
    private static final int ROUNDS = 140;

    private static final class Sample {
        final boolean heavy;
        final AtomicBoolean running = new AtomicBoolean();
        long firstTime;
        int updates, callbacks;
        Sample(boolean heavy) {
            this.heavy = heavy;
        }
    }

    static void before(Object world) {
        if (!measuring) {
            return;
        }
        var s = samples.get(world);
        if (s == null) {
            return;
        }
        check(IndependentFactories.independentWorker(), "unexpected foreground tick");
        check(s.running.compareAndSet(false, true), "overlapping simulation");
        peak.accumulateAndGet(concurrent.incrementAndGet(), Math::max);
        int serial = s.updates + 1;
        var level = (ServerLevel)world;
        level.getServer().execute(() -> {
            check(!s.running.get() && s.updates == serial, "callback crossed a simulation");
            s.callbacks++;
        });
        long work = s.heavy ? (stage == 1 ? 10 : 85) : (stage == 1 ? 1 : 2);
        long deadline = System.nanoTime() + work * MS;
        while (System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
    }

    static void after(Object world) {
        if (!measuring) {
            return;
        }
        var s = samples.get(world);
        if (s != null) {
            s.updates++;
            check(((ServerLevel)world).getGameTime() == s.firstTime + s.updates, "clock drift");
            check(s.running.compareAndSet(true, false), "missing start");
            concurrent.decrementAndGet();
        }
    }

    static void tick(MinecraftServer server) throws java.io.IOException {
        if (ticks == 8) {
            check(IndependentFactories.enabled(), "disabled scheduler");
            var service = FactoryRuntime.require(server);
            for (int i = 0; i < 11; i++) {
                // Reuse the ten test owners already pinned in the disposable template.
                var level = load(server, service.ensureOwned(new UUID(17, i + 1L)));
                samples.put(level, new Sample(i == 0));
            }
            check(samples.size() == 11, "world count");
            log("MIXED sampled=11 loaded=" + FactoryRuntime.loader(server).loadedOrStarting());
        }
        if (ticks == 120 || ticks == 120 + ROUNDS + 20) {
            IndependentFactories.quiesce(server);
            cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.drainPortals();
            stage++;
            for (var entry : samples.entrySet()) {
                var world = entry.getKey();
                var s = entry.getValue();
                s.firstTime = world.getGameTime();
                s.updates = s.callbacks = 0;
                ((Container)world.getBlockEntity(chest)).clearContent();
                var hopper = (Container)world.getBlockEntity(chest.above());
                hopper.clearContent();
                hopper.setItem(0, new ItemStack(Items.IRON_INGOT, 64));
            }
            peak.set(0);
            start = ticks;
            startTime = System.nanoTime();
            measuring = true;
        }
        if (!measuring || ticks - start < ROUNDS) {
            return;
        }
        double elapsed = (System.nanoTime() - startTime) / 1e9;
        IndependentFactories.quiesce(server);
        cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.drainPortals();
        measuring = false;
        check(concurrent.get() == 0 && peak.get() == 2, "unexpected worker usage " + peak);
        for (var entry : samples.entrySet()) {
            var s = entry.getValue();
            var world = entry.getKey();
            check(s.updates == s.callbacks, "missed callback");
            check(s.updates > 0 && s.updates <= ROUNDS, "starvation or extra permits");
            check(items(world, chest) > 0 && items(world, chest) + items(world, chest.above()) == 64, "hopper");
        }
        int[] light = samples.values().stream().filter(s -> !s.heavy).mapToInt(s -> s.updates).sorted().toArray();
        int heavy = samples.values().iterator().next().updates;
        log(String.format(Locale.ROOT, "MIXED phase=%d mainTPS=%.2f heavyTPS=%.2f minLightTPS=%.2f maxLightTPS=%.2f peak=%s heavy=%d light=%s",
            stage, ROUNDS / elapsed, heavy / elapsed, light[0] / elapsed, light[9] / elapsed, peak, heavy, Arrays.toString(light)));
        check(light[0] > ROUNDS * 0.85 && light[9] - light[0] <= 8, "uneven progress");
        if (stage == 2) {
            log("DONE");
            server.halt(false);
        }
    }

    private static void check(boolean valid, String why) {
        if (!valid) {
            throw new AssertionError(why);
        }
    }
}
