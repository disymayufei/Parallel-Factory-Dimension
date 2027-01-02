package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Blocks;

/** Main-thread queries must wait for their specific world, including queries which never call getChunk. */
final class WorldAccess {
    private static final AtomicBoolean processing = new AtomicBoolean();
    private static int read, otherBusy;
    private static ArmorStand entity;
    private static volatile boolean active;
    private static long start;

    static void before(Object world) {
        if (!active || (world != slow && world != fast)) {
            return;
        }
        check(IndependentFactories.independentWorker(), "not independent");
        if (world == slow) {
            check(processing.compareAndSet(false, true), "overlap");
        }
        long end = System.nanoTime() + (world == slow ? 70 : 120) * MS;
        long left;
        while ((left = end - System.nanoTime()) > 0) {
            LockSupport.parkNanos(left);
        }
    }

    static void after(Object world) {
        if (world == slow) {
            processing.set(false);
        }
    }

    static void tick(MinecraftServer server) throws java.io.IOException {
        if (ticks == 8) {
            var service = FactoryRuntime.require(server);
            slow = load(server, service.ensureOwned(new UUID(17, 1)));
            fast = load(server, service.ensureOwned(new UUID(17, 2)));
            entity = new ArmorStand(slow, 6.5, 76, 6.5);
            entity.setNoGravity(true);
            check(slow.addFreshEntity(entity), "spawn");
        }
        if (ticks == 75) {
            IndependentFactories.quiesce(server);
            start = slow.getGameTime();
            active = true;
            return;
        }
        check(ticks < 320, "timeout");
        if (!active || !processing.get()) {
            return;
        }
        boolean unrelated = IndependentFactories.busy(fast);
        switch (read++ % 6) {
            case 0 -> {
                boolean found = false;
                for (var candidate : slow.getAllEntities()) {
                    found |= candidate == entity;
                }
                check(found, "entity scan");
            }
            case 1 -> slow.getBlockTicks().count();
            case 2 -> slow.getFluidTicks().count();
            case 3 -> check(slow.getEntity(entity.getUUID()) == entity, "UUID query");
            case 4 -> check(slow.getBlockState(chest).is(Blocks.CHEST), "block query");
            case 5 -> check(slow.getChunkSource().getChunkNow(0, 0) != null, "loaded chunk");
            default -> throw new AssertionError();
        }
        check(!processing.get() && !IndependentFactories.busy(slow), "premature access " + read);
        if (unrelated) {
            check(IndependentFactories.busy(fast), "unrelated world collected");
            otherBusy++;
        }
        if (read == 12) {
            IndependentFactories.quiesce(server);
            active = false;
            check(otherBusy > 0 && slow.getGameTime() >= start + read, "test coverage");
            log("ACCESS PASS reads=" + read + " unrelatedOutstanding=" + otherBusy);
            log("DONE");
            server.halt(false);
        }
    }

    private static void check(boolean expected, String detail) {
        if (!expected) {
            throw new AssertionError(detail);
        }
    }
}
