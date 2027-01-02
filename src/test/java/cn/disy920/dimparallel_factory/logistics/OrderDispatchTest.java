package cn.disy920.dimparallel_factory.logistics;

import cn.disy920.dimparallel_factory.freight.CreateOrderJournal;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class OrderDispatchTest {
    private static CompoundTag order(boolean pulse, int network, long pos) {
        var data = new CompoundTag();
        data.putUUID("id", UUID.randomUUID());
        data.putUUID("network", new UUID(1, network));
        data.putString("level", "test:factory");
        data.putLong("pos", pos);
        data.putBoolean("redstone", pulse);
        data.putString("state", "queued");
        return data;
    }

    @Test void oldFullJournalRecoversWithoutSpendingPlayerOrForeignNetworkPermits(@TempDir Path dir) throws Exception {
        var before = new CreateOrderJournal(dir);
        var backlog = new LinkedHashSet<UUID>();
        for (int[] source : new int[][]{{5, 121}, {8, 97}, {11, 294}}) {
            for (int i = 0; i < source[1]; i++) { backlog.add(before.enqueue(order(true, 1, source[0]))); }
        }
        var restored = new CreateOrderJournal(dir);
        var dispatch = new OrderDispatch(restored.pendingOrders());
        assertFalse(dispatch.acquire(order(true, 1, 11)));
        var foreign = order(true, 2, 5);
        var player = order(false, 1, 5);
        assertTrue(dispatch.acquire(foreign));
        assertTrue(dispatch.acquire(player));
        dispatch.accepted(foreign);
        dispatch.accepted(player);
        assertSame(player, dispatch.poll());
        var first = dispatch.poll();
        assertEquals(5, first.getLong("pos"));
        dispatch.defer(first, OrderDispatch.Delay.BLOCKED);
        assertSame(foreign, dispatch.poll());
        for (long pos : new long[]{8, 11}) {
            var head = dispatch.poll();
            assertEquals(pos, head.getLong("pos"));
            dispatch.defer(head, OrderDispatch.Delay.BLOCKED);
        }
        assertNull(dispatch.poll());
        assertEquals(backlog.stream().toList(), new CreateOrderJournal(dir).pendingOrders().stream()
            .map(o -> o.getUUID("id")).toList());
        for (int i = 0; i < 5; i++) { dispatch.advance(); }
        int done = 0;
        CompoundTag next;
        while ((next = dispatch.poll()) != null) {
            UUID id = next.getUUID("id");
            assertTrue(backlog.remove(id));
            dispatch.finished(id);
            dispatch.finished(id);
            done++;
        }
        assertTrue(backlog.isEmpty());
        assertEquals(512, done);
        assertTrue(dispatch.acquire(order(true, 1, 11)));
    }

    @Test void oneSleepingHeadNeverLetsALaterPulseOvertakeIt() {
        var one = order(true, 1, 1);
        var two = order(true, 1, 1);
        var dispatch = new OrderDispatch(List.of(one, two));
        for (int duration : new int[]{5, 10, 20, 40, 80, 160, 200, 200}) {
            assertSame(one, dispatch.poll());
            dispatch.defer(one, OrderDispatch.Delay.BLOCKED);
            for (int i = 0; i < duration; i++) {
                assertNull(dispatch.poll());
                dispatch.advance();
            }
        }
        assertSame(one, dispatch.poll());
        dispatch.finished(one.getUUID("id"));
        assertSame(two, dispatch.poll());
        dispatch.defer(two, OrderDispatch.Delay.WORLD);
        dispatch.advance();
        assertSame(two, dispatch.poll());
    }

    @Test void checkpointsUseOnlyTheirVerificationLaneAndNeverEnterPacking() {
        var verify = order(true, 1, 5);
        verify.putString("state", "checkpoint");
        var fresh = order(true, 1, 5);
        var dispatch = new OrderDispatch(List.of(fresh, verify));
        assertSame(verify, dispatch.poll());
        dispatch.defer(verify, OrderDispatch.Delay.BLOCKED);
        assertSame(fresh, dispatch.poll());
        assertNull(dispatch.poll());
        for (String state : List.of("packing", "review", "packed", "closed")) {
            var stale = order(true, 1, 5);
            stale.putString("state", state);
            assertThrows(IllegalArgumentException.class, () -> dispatch.accepted(stale));
        }
    }

    @Test void networkAndSourceRotateEvenUnderSustainedLoad() {
        var data = new ArrayList<CompoundTag>();
        for (int round = 0; round < 5; round++) {
            for (int machine = 0; machine < 3; machine++) { data.add(order(true, 1, machine)); }
            data.add(order(true, 2, 8));
            data.add(order(false, 1, 1));
        }
        var dispatch = new OrderDispatch(data);
        for (int i = 0; i < 10; i++) {
            if (i < 5) {
                var user = dispatch.poll();
                assertFalse(user.getBoolean("redstone"));
                dispatch.finished(user.getUUID("id"));
            }
            var next = dispatch.poll();
            assertTrue(next.getBoolean("redstone"));
            assertEquals(i % 2 + 1, next.getUUID("network").getLeastSignificantBits());
            assertEquals(i % 2 == 0 ? (i / 2) % 3 : 8, next.getLong("pos"));
            dispatch.finished(next.getUUID("id"));
        }
    }

    @Test void pulseBudgetNeverConsumesPlayerCapacityAndConcurrentRejectionLeaksNothing() throws Exception {
        var dispatch = new OrderDispatch(List.of());
        var pulse = order(true, 1, 1);
        try (var pool = Executors.newFixedThreadPool(12)) {
            var work = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < 1024; i++) { work.add(pool.submit(() -> dispatch.acquire(pulse))); }
            int accepted = 0;
            for (var result : work) { if (result.get()) { accepted++; } }
            assertEquals(16, accepted);
            for (int i = 0; i < accepted; i++) { dispatch.rejected(pulse); }
        }
        for (int n = 1; n <= 4; n++) {
            for (int p = 1; p <= 4; p++) {
                for (int i = 0; i < 16; i++) { assertTrue(dispatch.acquire(order(true, n, p))); }
            }
            assertFalse(dispatch.acquire(order(true, n, 5)));
        }
        assertFalse(dispatch.acquire(order(true, 5, 1)));
        assertTrue(dispatch.acquire(order(false, 1, 1)));
        dispatch.rejected(pulse);
        assertTrue(dispatch.acquire(order(true, 5, 1)));
    }
}
