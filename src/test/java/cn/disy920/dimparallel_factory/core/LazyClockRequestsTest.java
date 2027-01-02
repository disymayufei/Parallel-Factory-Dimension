package cn.disy920.dimparallel_factory.core;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LazyClockRequestsTest {
    private record Target(String dimension, BlockPos pos) {}

    private final Map<Target, Map<Integer, String>> queues = new HashMap<>();

    private void publish() {
        LazyClockRequests.publish(queues, t -> t.pos.asLong());
    }

    @AfterEach
    void clear() {
        queues.clear();
        publish();
    }

    @Test
    void publishedPositionsAreIndependentOfMutableQueuesAndEmptyBuckets() {
        var pos = new BlockPos(-200, 72, 46);
        var key = new Target("overworld", pos);
        var bucket = new HashMap<Integer, String>();
        queues.put(key, bucket);
        publish();
        assertFalse(LazyClockRequests.mayHaveRequest(pos));
        bucket.put(2, "pending");
        publish();
        assertTrue(LazyClockRequests.mayHaveRequest(pos));
        assertFalse(LazyClockRequests.mayHaveRequest(pos.above()));
        bucket.clear();
        queues.clear();
        assertTrue(LazyClockRequests.mayHaveRequest(pos));
        publish();
        assertFalse(LazyClockRequests.mayHaveRequest(pos));
    }

    @Test
    void consumingOneDimensionCannotHideTheSamePositionInAnother() {
        var pos = BlockPos.ZERO;
        var primary = new Target("a", pos);
        var factory = new Target("b", pos);
        queues.put(primary, Map.of(1, "first"));
        queues.put(factory, Map.of(2, "second"));
        publish();
        assertTrue(LazyClockRequests.mayHaveRequest(pos));
        queues.remove(primary);
        publish();
        assertTrue(LazyClockRequests.mayHaveRequest(pos));
        queues.remove(factory);
        publish();
        assertFalse(LazyClockRequests.mayHaveRequest(pos));
    }
}
