package cn.disy920.dimparallel_factory.mixin;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.minecraft.SharedConstants;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SableAnimationRandomTest {
    @Test
    void sublevelSamplingAndAnAnimationCallbackCanShareTheSameSequence() throws Exception {
        SharedConstants.tryDetectVersion();
        int draws = 100_000;
        var mixin = new SableAnimationRandomMixin() {};
        var animation = mixin.dimparallel_factory$protectAnimationRandom(RandomSource.create(42));
        var expected = RandomSource.create(42);
        for (int i = 0; i < draws; i++) {
            Mth.randomBetweenInclusive(expected, -16, 15);
            expected.nextFloat();
        }

        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Void> samplePositions = () -> {
                start.await();
                for (int i = 0; i < draws; i++) {
                    Mth.randomBetweenInclusive(animation, -16, 15);
                }
                return null;
            };
            var positions = pool.submit(samplePositions);
            var effects = pool.submit(() -> {
                start.await();
                for (int i = 0; i < draws; i++) {
                    animation.nextFloat();
                }
                return null;
            });
            start.countDown();
            positions.get(10, TimeUnit.SECONDS);
            effects.get(10, TimeUnit.SECONDS);
            // Both operations advance the generator once, regardless of interleaving.
            assertEquals(expected.nextLong(), animation.nextLong());
        } finally {
            pool.shutdownNow();
        }
    }
}
