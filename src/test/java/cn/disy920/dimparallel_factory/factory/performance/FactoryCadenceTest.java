package cn.disy920.dimparallel_factory.factory.performance;

import static cn.disy920.dimparallel_factory.factory.performance.FactoryCadence.Mode.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class FactoryCadenceTest {
    @Test
    void usesLocalSimulationTimeAndDiscardsOldSlowSamples() {
        var clock = new FactoryCadence();
        assertTrue(clock.snapshot(0).isEmpty());
        clock.record(0, 500, INDEPENDENT_EMPTY);
        assertTrue(clock.snapshot(0).orElseThrow().ticksPerSecond().isEmpty());
        for (int i = 1; i <= 50; i++) {
            clock.record(i * 100_000_000L, 500 + i, INDEPENDENT_PLAYERS);
        }
        var slow = clock.snapshot(5_000_000_000L).orElseThrow();
        assertEquals(10, slow.ticksPerSecond().orElseThrow());
        assertEquals(INDEPENDENT_PLAYERS, slow.mode());
        for (int i = 1; i <= 100; i++) {
            clock.record(5_000_000_000L + i * 50_000_000L, 550 + i, JOINED_WORKER);
        }
        var joined = clock.snapshot(10_000_000_000L).orElseThrow();
        assertEquals(20, joined.ticksPerSecond().orElseThrow());
        assertEquals(JOINED_WORKER, joined.mode());
        assertEquals(0, clock.snapshot(15_000_000_000L).orElseThrow().ticksPerSecond().orElseThrow());
    }

    @Test
    void frozenRoundsDoNotCountAsTicksAndTimeResetReinitializesTheWindow() {
        var clock = new FactoryCadence();
        for (int i = 0; i <= 100; i++) {
            clock.record(i * 50_000_000L, 1000 + i / 4, INDEPENDENT_EMPTY);
        }
        assertEquals(5, clock.snapshot(5_000_000_000L).orElseThrow().ticksPerSecond().orElseThrow());
        clock.record(5_100_000_000L, 1, MAIN);
        var reset = clock.snapshot(5_100_000_000L).orElseThrow();
        assertEquals(MAIN, reset.mode());
        assertTrue(reset.ticksPerSecond().isEmpty());
        clock.record(5_150_000_000L, 1, MAIN);
        assertEquals(0, clock.snapshot(5_150_000_000L).orElseThrow().ticksPerSecond().orElseThrow());
    }
}
