package cn.disy920.dimparallel_factory.factory.performance;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FactoryExplosionWorkTest {
    @Test
    void normalAndPathologicalRadii() {
        assertEquals(4f, FactoryExplosionWork.radius(4));
        assertEquals(32f, FactoryExplosionWork.radius(Float.MAX_VALUE));
        assertEquals(0f, FactoryExplosionWork.radius(Float.POSITIVE_INFINITY));
        assertEquals(0f, FactoryExplosionWork.radius(Float.NaN));
        assertEquals(0f, FactoryExplosionWork.radius(-1));
        assertFalse(FactoryExplosionWork.validPoint(0, Double.NaN, 0));
    }

    @Test
    void boundedEvenWhenRayEnergyNeverDecreases() {
        var work = new FactoryExplosionWork(null);
        assertFalse(work.step(new BlockPos(66,0,0), 0,0,0));
        int samples = 1;
        while (work.hasBlockSteps()) {
            work.step(BlockPos.ZERO, 0, 0, 0);
            samples++;
            assertTrue(samples <= 65_536);
        }
        assertEquals(65_536, samples);
        assertFalse(work.step(BlockPos.ZERO, 0, 0, 0));
    }
}
