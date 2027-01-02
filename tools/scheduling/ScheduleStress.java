package cn.disy920.dimparallel_factory.core;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public final class ScheduleStress {
    public static void main(String[] args) {
        Random random = new Random(17187);
        for (int workers : new int[]{1,2,4,16}) {
            try (var pool = Executors.newFixedThreadPool(workers)) {
                for (int run=0;run<250;run++) {
                    int n=100;
                    var plan=new DimensionWorkSchedule<Integer>(pool,workers);
                    var expected=new int[n];
                    var counts=new AtomicIntegerArray(n);
                    var completed=new AtomicInteger();
                    for (int i=0;i<n;i++) {
                        Set<Integer> sources = new HashSet<>();
                        for (int j=random.nextInt(5);j>0;j--) {
                            sources.add(random.nextInt(n));
                        }
                        Map<Integer,Integer> ticket=new HashMap<>();
                        ticket.put(i,expected[i]++);
                        for (int key : sources) {
                            if (key!=i) {
                                ticket.put(key,expected[key]++);
                            }
                        }
                        plan.submit(i,sources,1+random.nextInt(1_000_000),()->{
                            ticket.forEach((key,turn)->{
                                if (!counts.compareAndSet(key,turn,-1)) {
                                    throw new AssertionError("overlap or out of order");
                                }
                            });
                            Thread.yield();
                            ticket.forEach((key,turn)->counts.set(key,turn+1));
                            completed.incrementAndGet();
                        });
                    }
                    plan.start();
                    plan.await();
                    if (completed.get()!=n) {
                        throw new AssertionError("incomplete");
                    }
                    for (int k=0;k<n;k++) {
                        if (counts.get(k)!=expected[k]) {
                            throw new AssertionError("wrong access count");
                        }
                    }
                }
            }
            System.out.println("PASS workers="+workers+" rounds=250 worlds=100");
        }
    }
}
