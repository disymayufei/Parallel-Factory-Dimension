package cn.disy920.dimparallel_factory.core;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
public final class ScheduleBench {
    static final long MS = 1_000_000L;
    static long run(ExecutorService pool, boolean balanced, int lights, int heavies, int workers, long small, long large, long[] startDelay) {
        var futures = new ArrayList<CompletableFuture<Void>>();
        var plan = new DimensionWorkSchedule<Integer>(pool, workers);
        var count = new AtomicInteger();
        long start = System.nanoTime();
        for (int i = 0; i < lights + heavies; i++) {
            final int idx = i;
            long cost = idx < lights ? small : large;
            Runnable tick = () -> {
                long begin = System.nanoTime();
                if (idx >= lights) {
                    startDelay[idx - lights] = begin - start;
                }
                while (System.nanoTime() - begin < cost) {
                    Thread.onSpinWait();
                }
                count.incrementAndGet();
            };
            if (balanced) {
                plan.submit(i,Set.of(),cost,tick);
            } else {
                futures.add(CompletableFuture.runAsync(tick,pool));
            }
        }
        if (balanced) {
            plan.start();
            plan.await();
        } else {
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        }
        if (count.get() != lights + heavies) {
            throw new AssertionError();
        }
        return System.nanoTime() - start;
    }
    public static void main(String[] args) {
        try (var pool = Executors.newFixedThreadPool(2)) {
            long[][] total = new long[2][31];
            long[][] delay = new long[2][31];
            for (int i=-5; i<31; i++) {
                for (int j=0; j<2; j++) {
                    int k = (i+j)&1;
                    long[] times = new long[1];
                    long nanos = run(pool,k==1,10,1,2,MS,10*MS,times);
                    if (i>=0) {
                        total[k][i]=nanos;
                        delay[k][i]=times[0];
                    }
                }
            }
            for (int k=0;k<2;k++) {
                Arrays.sort(delay[k]);
                Arrays.sort(total[k]);
                System.out.printf("mode=%s totalMedian=%.3f ms heavyDelayMedian=%.3f ms%n",k==1?"balanced":"fifo",total[k][15]/1e6,delay[k][15]/1e6);
            }
        }
    }
}
