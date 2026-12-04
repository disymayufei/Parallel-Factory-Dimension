package cn.disy920.dimparallel_factory.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DimensionWorkScheduleTest {
    @Test
    void queuesOnlyReadyWorldsAndOrdersCompetingRequestsWithoutParkingWorkers() {
        var ready = new ArrayDeque<Runnable>();
        var result = new ArrayList<String>();
        var schedule = new DimensionWorkSchedule<String>(ready::add);
        schedule.submit("B", Set.of("A"), () -> result.add("B"));
        schedule.submit("C", Set.of("A"), () -> result.add("C"));
        schedule.submit("A", Set.of("B"), () -> result.add("A"));
        schedule.submit("D", Set.of(), () -> result.add("D"));
        assertEquals(2, ready.size());
        ready.removeLast().run();
        assertEquals(List.of("D"), result);
        while (!ready.isEmpty()) {
            ready.remove().run();
        }
        schedule.await();
        assertEquals(List.of("D", "B", "C", "A"), result);
    }

    @Test
    void failedTickPreventsDependentInventoryAccess() {
        var ready = new ArrayDeque<Runnable>();
        var schedule = new DimensionWorkSchedule<String>(ready::add);
        schedule.submit("A", Set.of(), () -> { throw new IllegalStateException("failed"); });
        schedule.submit("B", Set.of("A"), () -> fail("read after failed supplier tick"));
        ready.remove().run();
        assertTrue(ready.isEmpty());
        assertInstanceOf(IllegalStateException.class, assertThrows(CompletionException.class, schedule::await).getCause());
    }
}
