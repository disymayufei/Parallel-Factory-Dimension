package cn.disy920.dimparallel_factory.factory.performance;

import org.junit.jupiter.api.Test;
import static cn.disy920.dimparallel_factory.factory.performance.FactoryHeat.Stage.*;
import static cn.disy920.dimparallel_factory.factory.performance.FactoryHeat.MS;
import static org.junit.jupiter.api.Assertions.*;

class FactoryHeatTest {
    private final FactoryHeat heat=new FactoryHeat(false);
    private long now;
    private void run(int count, double ms, boolean simulationRan) {
        for (int i=0;i<count;i++) {
            if (simulationRan) {
                heat.sample(now,Math.round(ms*MS));
            } else {
                heat.interrupt();
            }
            now+=50*MS;
        }
    }

    @Test
    void escalatingTimersOverlapAndLowSpeedDoesNotResetLockTimer() {
        run(100,50,true); assertEquals(NORMAL,heat.stage());
        run(1,50,true); assertEquals(WARN,heat.stage());
        run(200,50,true); assertEquals(LOW,heat.stage());
        run(900,50,true); assertEquals(LOCKED,heat.stage());
    }

    @Test
    void watchAndHalfHaveIndependentTimersAndRecoveryNeedsFiveSeconds() {
        run(201,30,true); assertEquals(WATCH,heat.stage());
        run(100,29,true); assertEquals(WATCH,heat.stage());
        run(1,29,true); assertEquals(NORMAL,heat.stage());
        run(301,40,true); assertEquals(HALF,heat.stage());
    }

    @Test
    void lockTimerCountsElapsedTimeBetweenScheduledSimulationTicks() {
        run(301,95,true);
        assertEquals(LOW,heat.stage());
        // 工厂降至四分之一速度时，每四个服务器刻才产生一份实际模拟耗时样本。
        while (now < 60_000*MS) {
            heat.sample(now,95*MS);
            now+=200*MS;
        }
        assertEquals(LOW,heat.stage());
        heat.sample(now,95*MS);
        assertEquals(LOCKED,heat.stage());
    }

    @Test
    void repeatedDistinctBurstsRequireHighWindowMean() {
        for(int i=0;i<3;i++){run(42,61,true);run(1,38,true);}
        assertNotEquals(LOCKED,heat.stage());
        run(42,61,true); assertEquals(LOCKED,heat.stage());
    }

    @Test
    void isolatedBurstsAndASingleLongBurstDoNotTripFastLock() {
        run(500,2,true);
        for(int i=0;i<4;i++){run(42,61,true);run(1,2,true);}
        run(180,62,true); assertNotEquals(LOCKED,heat.stage());
    }

    private void reachFullTrial() {
        run(1201,50,true); heat.startTrial();
        run(20,15,true); assertEquals(TEST_HALF,heat.stage());
        run(20,15,true); assertEquals(TEST_FULL,heat.stage());
    }

    @Test
    void fullSpeedRequiresStrictlyBelow35ForFiveUninterruptedSeconds() {
        reachFullTrial();
        run(100,34.999,true); assertEquals(TEST_FULL,heat.stage());
        run(1,35,true);
        run(100,34.999,true); assertEquals(TEST_FULL,heat.stage());
        run(1,34.999,true); assertEquals(NORMAL,heat.stage());
    }

    @Test
    void pausedAndMissingSamplesCannotUnlock() {
        reachFullTrial(); run(99,3,true); run(160,2,false);
        run(99,3,true); heat.interrupt(); now+=60000*MS;
        run(100,3,true); assertEquals(TEST_FULL,heat.stage());
        run(1,3,true); assertEquals(NORMAL,heat.stage());
    }

    @Test
    void twoSevereTrialTicksRelock() {
        reachFullTrial(); run(2,61,true); assertEquals(LOCKED,heat.stage());
    }
}
