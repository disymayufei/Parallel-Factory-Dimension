package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

final class ManagedProbe {
    private static final List<CompletableFuture<Boolean>> reads = new ArrayList<>();
    private static int duringReads;
    private static boolean startedDuring, transferDuring;
    static volatile int joinedDuring, pollsDuring;

    private static void check(boolean condition, String text) {
        if (!condition) {
            throw new AssertionError(text);
        }
    }

    static void start(MinecraftServer server) {
        check(IndependentFactories.enabled(), "independent mode inactive");
        IndependentFactories.quiesce(server);
        DimensionTickCoordinator.drainPortals();
        begin(2);
    }

    private static void settle(MinecraftServer server) {
        IndependentFactories.quiesce(server);
        finish();
        check(early.get() == 0 && replay.get() == slowCount.get(), "early or missing replay");
        check(rawEarly.get() == 0 && rawDone.get() == slowCount.get(), "unsafe server.execute");
        check(skipped.get() == 0 && buttonTicks == 20, "local clock");
        check(items(slow, chest) + items(slow, chest.above()) == 64, "slow inventory total");
        check(items(fast, chest) + items(fast, chest.above()) == 64, "fast inventory total");
        check(Math.abs(items(slow, chest) - slowCount.get() / 8.0) <= 1, "slow hopper rate");
        check(Math.abs(items(fast, chest) - fastCount.get() / 8.0) <= 1, "fast hopper rate");
    }

    static void next(MinecraftServer server) {
        if (phase == 2) {
            if (System.nanoTime() - began < 5000 * MS) {
                return;
            }
            settle(server);
            check(overlap > 0, "server made no progress while worker was busy");
            begin(3);
            return;
        }

        step++;
        if (step <= 50 && step % 4 == 1) {
            submitted += 1 - input.insertItem(0, new ItemStack(Items.DIAMOND), false).getCount();
        }
        if (step % 10 == 1 && step <= 100) {
            if (busy.get()) {
                duringReads++;
            }
            reads.add(DimensionTickCoordinator.submitIdleLevel(slow, () -> {
                slow.getBlockState(chest);
                return busy.get();
            }));
        }
        if (step >= 10 && passenger == null && busy.get()) {
            var stand = new ArmorStand(server.overworld(), 4.5, 88, 4.5);
            stand.setNoGravity(true);
            check(server.overworld().addFreshEntity(stand), "spawn failed");
            passenger = stand.getUUID();
            transferDuring = busy.get();
            long stamp = System.nanoTime();
            var moved = stand.changeDimension(new DimensionTransition(slow, new Vec3(4.5, 88, 4.5),
                Vec3.ZERO, 0, 0, DimensionTransition.DO_NOTHING));
            check(moved != null && !busy.get(), "transfer failed or overlapped");
            log("TRANSFER during=" + transferDuring + " ms=" + (System.nanoTime()-stamp)/1e6);
        }
        if (step >= 35 && !saved && busy.get()) {
            startedDuring = busy.get();
            long stamp = System.nanoTime();
            saved = server.saveEverything(false, true, true);
            log("FLUSH during=" + startedDuring + " ok=" + saved + " saveBusy=" + saveBusy
                + " ms=" + (System.nanoTime()-stamp)/1e6);
        }
        if (step >= 100 && (submitted == pulled.get() || step >= 150)) {
            settle(server);
            int overlapReads = 0;
            for (var read : reads) {
                if (read.join()) {
                    overlapReads++;
                }
            }
            boolean located = passenger != null && slow.getEntity(passenger) != null && server.overworld().getEntity(passenger) == null;
            log("INTEROP submitted=" + submitted + " extracted=" + pulled + " queuedDuring=" + duringReads
                + " idleWhileBusy=" + overlapReads + "/" + reads.size() + " transferLocated=" + located
                + " joinedDuring=" + joinedDuring + " saveBusy=" + saveBusy + " pollsDuring=" + pollsDuring);
            check(overlapReads == 0 && duringReads > 0 && reads.size() == 10, "not all reads safe or exercised");
            check(submitted > 0 && submitted == pulled.get(), "freight transfer");
            check(located && transferDuring && joinedDuring == 0, "unsafe entity transfer");
            check(calls.get() > 0, "no server calls");
            check(saved && startedDuring && saveBusy == 0 && pollsDuring == 0, "unsafe save or chunk poll");
            log("DONE");
            server.halt(false);
        }
    }
}
