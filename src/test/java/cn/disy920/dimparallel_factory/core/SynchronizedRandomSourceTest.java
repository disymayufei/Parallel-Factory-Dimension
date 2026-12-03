package cn.disy920.dimparallel_factory.core;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SynchronizedRandomSourceTest {
    @Test
    void independentWrappersAroundOneSequenceDoNotLoseUpdates() throws Exception {
        int threads=8, draws=10000;
        var expected=RandomSource.create(12345);
        for(int i=0;i<threads*draws;i++) expected.nextLong();
        long expectedNext=expected.nextLong();
        var underlying=RandomSource.create(12345); var lock=new Object();
        var pool=Executors.newFixedThreadPool(threads); var start=new CountDownLatch(1);
        try {
            var futures=new ArrayList<java.util.concurrent.Future<?>>();
            for(int i=0;i<threads;i++) futures.add(pool.submit(()->{
                var wrapper=new SynchronizedRandomSource(underlying,lock);
                start.await(); for(int n=0;n<draws;n++) wrapper.nextLong(); return null;
            }));
            start.countDown();
            for(var future:futures) future.get(30,TimeUnit.SECONDS);
            assertEquals(expectedNext,new SynchronizedRandomSource(underlying,lock).nextLong());
        } finally {start.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
}
