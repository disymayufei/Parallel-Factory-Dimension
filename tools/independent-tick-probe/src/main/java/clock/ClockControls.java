package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

final class ClockControls {
    private static final AtomicBoolean updating = new AtomicBoolean();
    private static final AtomicInteger runs = new AtomicInteger(), replayed = new AtomicInteger();
    private static volatile boolean measuring, finishing;
    private static int frozen, thawed, unloading, opened, closing;
    private static long atFreeze, atUnload, atStop;
    private static int held;
    private static int handoffs;

    private static void queueChange(net.minecraft.server.level.ServerLevel target) {
        DimensionTickCoordinator.deferTo(target, () -> {
            check(!updating.get(), "handoff raced active world");
            target.setBlockAndUpdate(chest.east(2), net.minecraft.world.level.block.Blocks.GOLD_BLOCK.defaultBlockState());
            handoffs++;
        });
    }

    private static void check(boolean ok, String why) {
        if (!ok) {
            throw new AssertionError(why + " at round " + ticks);
        }
    }

    static void before(Object world) {
        if (!measuring || world != slow) {
            return;
        }
        check(updating.compareAndSet(false, true), "overlapping ticks");
        boolean background = IndependentFactories.independentWorker();
        check(!background || managed && !slow.getServer().tickRateManager().isFrozen(), "unsafe scheduling");
        if (background) {
            runs.incrementAndGet();
            slow.getServer().execute(() -> {
                check(!updating.get(), "early callback");
                replayed.incrementAndGet();
            });
        }
    }

    static void after(Object world) {
        if (!measuring || world != slow) {
            return;
        }
        // The normal handoff queue drains inside ServerLevel.tick, after LevelTickEvent.Pre.
        // Queue the last edit after that drain, while this tick still owns the world.
        if (IndependentFactories.independentWorker()) {
            finishing = true;
            long stop = System.nanoTime() + 85 * MS;
            long remaining;
            while ((remaining = stop - System.nanoTime()) > 0) {
                LockSupport.parkNanos(remaining);
            }
            finishing = false;
        }
        if (!managed && (ticks == unloading || ticks == closing)) {
            // The overworld already finished its tick. Its handoff posts the final factory edit.
            var target = slow;
            DimensionTickCoordinator.deferTo(target.getServer().overworld(), () -> queueChange(target));
        }
        updating.set(false);
    }

    static void tick(MinecraftServer server) throws Exception {
        var loader = FactoryRuntime.loader(server);
        check(ticks < 400, "controls timeout");
        if (ticks == 8) {
            check(IndependentFactories.enabled() == managed, "wrong scheduler");
            slow = load(server, FactoryRuntime.require(server).ensureOwned(actor));
            ((Container)slow.getBlockEntity(chest.above())).setItem(0, new ItemStack(Items.COBBLESTONE, 64));
            measuring = true;
            return;
        }
        if (ticks < 60) {
            return;
        }
        var clock = server.tickRateManager();
        if (frozen == 0) {
            if (managed && !finishing) {
                return;
            }
            clock.setFrozen(true);
            check(!updating.get() && !IndependentFactories.busy(slow), "froze mid-tick");
            atFreeze = slow.getGameTime();
            held = items(slow, chest);
            frozen = ticks;
            return;
        }
        if (thawed == 0) {
            int age = ticks - frozen;
            long expected = Math.min(3, Math.max(0, age - 12));
            check(slow.getGameTime() == atFreeze + expected, "frozen clock drift");
            if (age <= 12) {
                check(items(slow, chest) == held, "hopper during freeze");
            }
            if (age == 12) {
                check(clock.stepGameIfPaused(3), "step command");
            } else if (age == 25) {
                clock.setFrozen(false);
                thawed = ticks;
                log("CONTROL freeze=12 step=3 measured=" + (slow.getGameTime() - atFreeze));
            }
            return;
        }
        if (ticks - thawed < 15) {
            return;
        }
        if (unloading == 0) {
            if (managed && !finishing) {
                return;
            }
            // The joined control is about to tick, the managed world is already in its Post hook.
            atUnload = slow.getGameTime() + (managed ? 0 : 1);
            if (managed) queueChange(slow);
            loader.requestUnload(slow.dimension(), actor);
            unloading = ticks;
            return;
        }
        if (opened == 0) {
            if (loader.isClosing(slow.dimension())) {
                return;
            }
            check(server.getLevel(slow.dimension()) == null && !updating.get(), "closed before release");
            check(slow.getGameTime() == atUnload, "extra tick during unload " + (slow.getGameTime() - atUnload));
            check(runs.get() == replayed.get(), "callback outstanding on unload");
            var previousWorld = slow;
            slow = loader.load(slow.dimension()).orElseThrow();
            slow.getChunkAt(chest);
            check(previousWorld != slow && slow.getGameTime() == atUnload, "cold restore");
            check(items(slow, chest) + items(slow, chest.above()) == 64, "reload inventory");
            check(handoffs == 1 && slow.getBlockState(chest.east(2))
                .is(net.minecraft.world.level.block.Blocks.GOLD_BLOCK), "unload lost handoff");
            opened = ticks;
            log("CONTROL reloaded elapsed=" + (opened - unloading) + " uncommittedTicks=0 inventory=64 handoffs=" + handoffs);
            return;
        }
        if (ticks - opened >= 15 && (!managed || finishing)) {
            closing = ticks;
            atStop = slow.getGameTime();
            if (managed) queueChange(slow);
            log("CONTROL stopWhileUpdating=" + updating.get());
            server.halt(false);
        }
    }

    static void stop() {
        check(closing != 0 && !updating.get() && !IndependentFactories.busy(slow), "unsafe shutdown");
        check(runs.get() == replayed.get() && managed == (runs.get() > 0), "missing stop callbacks");
        check(handoffs == 2, "stop lost handoff");
        check(!managed || slow.getGameTime() == atStop, "extra factory tick on stop");
        log("CONTROL PASS background=" + runs + " callbacks=" + replayed + " handoffs=" + handoffs
            + " stopAdvance=" + (slow.getGameTime() - atStop));
        log("DONE");
    }
}
