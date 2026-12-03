package cn.disy920.dimparallel_factory.factory;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.CountDownLatch;
import static org.junit.jupiter.api.Assertions.*;

class FactoryCapacityTest {
    @Test
    void defaultLimitAndFullMessageMatchServerPolicy() {
        assertEquals(20, FactoryCapacity.DEFAULT_LIMIT);
        assertEquals("工厂维度加载数量已达到最大，请等待其他玩家离开后再行进入", FactoryCapacity.FULL_MESSAGE);
    }

    @Test
    void startingAndActiveFactoriesCountUntilStopCompletes() {
        var capacity = new FactoryCapacity(2);
        assertTrue(capacity.reserve("factory:a"));
        assertTrue(capacity.reserve("factory:b"));
        assertTrue(capacity.reserve("factory:a"));
        assertFalse(capacity.reserve("factory:c"));
        capacity.stopConfirmed("factory:a");
        assertTrue(capacity.reserve("factory:c"));
        assertEquals(2, capacity.inUse());
    }

    @Test
    void loweringLimitNeverEvictsRunningFactories() {
        var capacity = new FactoryCapacity(2);
        capacity.reserve("factory:a");
        capacity.reserve("factory:b");
        capacity.setLimit(1);
        assertFalse(capacity.reserve("factory:c"));
        assertEquals(2, capacity.inUse());
        capacity.stopConfirmed("factory:a");
        assertFalse(capacity.reserve("factory:c"));
        capacity.stopConfirmed("factory:b");
        assertTrue(capacity.reserve("factory:c"));
    }

    @Test
    void concurrentStartsCannotExceedCapacity() throws Exception {
        var capacity = new FactoryCapacity(20);
        var executor = Executors.newFixedThreadPool(24);
        var gate = new CountDownLatch(1);
        var results = new ArrayList<java.util.concurrent.Future<Boolean>>();
        try {
            for (int i = 0; i < 100; i++) {
                String dimension = "factory:" + i;
                results.add(executor.submit(() -> { gate.await(); return capacity.reserve(dimension); }));
            }
            gate.countDown();
            int admitted = 0;
            for (var result : results) if (result.get()) {
                admitted++;
            }
            assertEquals(20, admitted);
            assertEquals(20, capacity.inUse());
        } finally {
            executor.shutdownNow();
        }
    }
}
