package probe;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.pinkcats.createlazytick.Channel.ClientData;
import net.pinkcats.createlazytick.Channel.ClockSyncPacket;
import net.pinkcats.createlazytick.bridge.Create.ISmartBlockEntityControl;
import net.pinkcats.createlazytick.helper.NetworkSyncHelper;

import static probe.TickBench.check;

/** Only run on a new, marked server with the exact Lazy Tick build under test. */
final class ClockQueueCheck {
    private static final BlockPos POS = new BlockPos(-25, 70, 9);
    private static final int WORKERS = 8;
    private static final int ROUNDS = 512;

    static void run(ServerLevel level) throws Exception {
        var packet = ClockSyncPacket.class;
        Method enqueue = packet.getDeclaredMethod("enqueuePendingRequest", ClientData.class);
        enqueue.setAccessible(true);
        Method take = packet.getDeclaredMethod("takePendingRequest", String.class, BlockPos.class);
        for (Method m : List.of(enqueue, take)) {
            check(Modifier.isStatic(m.getModifiers()) && Modifier.isSynchronized(m.getModifiers()),
                "queue method is not guarded " + m);
        }
        var count = packet.getDeclaredField("pendingRequestCount");
        count.setAccessible(true);
        check(count.getInt(null) == 0, "unclean test queue");
        String world = level.dimension().location().toString();
        String other = "test:clock_other";
        var callbacks = new ArrayList<Integer>();
        var control = (ISmartBlockEntityControl) Proxy.newProxyInstance(
            ISmartBlockEntityControl.class.getClassLoader(), new Class<?>[]{ISmartBlockEntityControl.class},
            (proxy, method, args) -> {
                check(!Thread.holdsLock(packet), "machine callback under queue lock");
                if ("CLT$onClientRequest".equals(method.getName())) {
                    callbacks.add((int) args[0]);
                } else {
                    check("lazytick$setSyncedTier".equals(method.getName()), "unexpected machine method " + method);
                    check((int) args[0] == 5 && (int) args[1] == 8, "wrong tier");
                    callbacks.add(-1);
                }
                return null;
            });
        var miss = new BlockPos(100, 70, 73) {
            @Override public BlockPos immutable() {
                throw new AssertionError("constructed a request key for a guaranteed miss");
            }
        };
        NetworkSyncHelper.createLazyTick$syncPacketData(control, level, miss, 5, 8);
        var expired = new ClientData(7, world, POS);
        var created = ClientData.class.getDeclaredField("createdAtMillis");
        created.setAccessible(true);
        created.setLong(expired, System.currentTimeMillis() - 30_000L);
        enqueue.invoke(null, expired);
        enqueue.invoke(null, new ClientData(42, other, POS));
        for (int id : new int[]{11, 11, 12, 0}) {
            enqueue.invoke(null, new ClientData(id, world, POS));
        }
        check(count.getInt(null) == 4, "expiry or duplicate handling");
        NetworkSyncHelper.createLazyTick$syncPacketData(control, level, miss, 5, 8);
        for (int i = 0; i < 4; i++) {
            NetworkSyncHelper.createLazyTick$syncPacketData(control, level, POS, 5, 8);
        }
        check(callbacks.equals(List.of(11, -1, 12, -1, -1)), "wrong queue order " + callbacks);
        check(count.getInt(null) == 1, "wrong cross-dimension count");
        check(ClockSyncPacket.takePendingRequest(other, POS).getExtraData() == 42, "lost other dimension");

        // Shared target, exactly one recipient per request.
        for (int id = 1; id <= 64; id++) {
            enqueue.invoke(null, new ClientData(id, world, POS));
        }
        Set<Integer> seen = ConcurrentHashMap.newKeySet();
        parallel(id -> {
            ClientData data;
            while ((data = ClockSyncPacket.takePendingRequest(world, POS)) != null) {
                int value = data.getExtraData();
                check(value >= 1 && value <= 64 && seen.add(value), "duplicate or invalid request");
            }
        });
        check(seen.size() == 64 && count.getInt(null) == 0, "lost request");

        // Independent producers and consumers at the same coordinates.
        parallel(id -> {
            String dimension = "test:clock_" + id;
            for (int round = 0; round < ROUNDS; round++) {
                enqueue.invoke(null, new ClientData(round, dimension, POS));
                enqueue.invoke(null, new ClientData(round, dimension, POS));
                var data = ClockSyncPacket.takePendingRequest(dimension, POS);
                check(data != null && data.getExtraData() == round && data.getDimension().equals(dimension), "wrong reply");
                check(ClockSyncPacket.takePendingRequest(dimension, POS) == null, "double consumption");
            }
        });
        check(count.getInt(null) == 0, "leaked queue count");
        NetworkSyncHelper.createLazyTick$syncPacketData(control, level, miss, 5, 8);
        System.out.println("PROBE_CLOCK_PASS contested=" + seen.size() + " unique=" + WORKERS * ROUNDS
            + " duplicate=" + WORKERS * ROUNDS + " final=0");
    }

    private static void parallel(Work work) throws Exception {
        var pool = Executors.newFixedThreadPool(WORKERS);
        var gate = new CountDownLatch(1);
        var jobs = new ArrayList<Future<Void>>();
        try {
            for (int i = 0; i < WORKERS; i++) {
                int id = i;
                jobs.add(pool.submit(() -> {
                    gate.await();
                    work.run(id);
                    return null;
                }));
            }
            gate.countDown();
            for (var job : jobs) {
                job.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private interface Work {
        void run(int id) throws Exception;
    }
}
