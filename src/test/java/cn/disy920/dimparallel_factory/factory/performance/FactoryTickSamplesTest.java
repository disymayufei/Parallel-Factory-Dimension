package cn.disy920.dimparallel_factory.factory.performance;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FactoryTickSamplesTest {
    @Test
    void snapshotUsesOnlyTheMostRecentSamples() {
        var samples = new FactoryTickSamples(3);
        assertTrue(samples.snapshot().isEmpty());
        samples.record(1_000_000);
        samples.record(2_000_000);
        samples.record(3_000_000);
        samples.record(9_000_000);
        var result = samples.snapshot().orElseThrow();
        assertEquals(3, result.count());
        assertEquals(14_000_000.0 / 3, result.averageNanos());
        assertEquals(9_000_000, result.p95Nanos());
        assertEquals(9_000_000, result.maxNanos());
    }

    @Test
    void rejectsInvalidSamplesAndCapacity() {
        assertThrows(IllegalArgumentException.class, () -> new FactoryTickSamples(0));
        var samples = new FactoryTickSamples(1);
        assertThrows(IllegalArgumentException.class, () -> samples.record(-1));
        assertTrue(samples.snapshot().isEmpty());
    }
}
