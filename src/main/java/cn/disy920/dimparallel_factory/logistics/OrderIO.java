package cn.disy920.dimparallel_factory.logistics;

import cn.disy920.dimparallel_factory.freight.CreateOrderJournal;
import java.io.IOException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** The disk thread owns the journal. World callbacks run after dimension workers have joined. */
final class OrderIO implements AutoCloseable {
    interface Task<T> { T run(CreateOrderJournal journal) throws IOException; }

    private final CreateOrderJournal journal;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(Thread.ofPlatform()
        .daemon().name("Factory order storage").factory());
    private final ConcurrentLinkedQueue<Runnable> completions = new ConcurrentLinkedQueue<>();
    private final AtomicInteger outstanding = new AtomicInteger();
    private volatile boolean failed;

    OrderIO(CreateOrderJournal journal) { this.journal = journal; }
    private static final int MAX_PENDING = 64;
    boolean busy() { return outstanding.get() >= MAX_PENDING; }

    <T> boolean trySubmit(Task<T> work, Consumer<T> done) {
        int previous = outstanding.getAndUpdate(n -> n < MAX_PENDING ? n + 1 : n);
        if (previous >= MAX_PENDING) { return false; }
        schedule(work, done);
        return true;
    }

    <T> void submit(Task<T> work, Consumer<T> done) {
        outstanding.incrementAndGet();
        schedule(work, done);
    }

    private <T> void schedule(Task<T> work, Consumer<T> done) {
        writer.execute(() -> {
            try {
                if (failed) { outstanding.decrementAndGet(); return; }
                T value = work.run(journal);
                completions.add(() -> {
                    outstanding.decrementAndGet();
                    done.accept(value);
                });
            } catch (Exception error) {
                failed = true;
                CreateOrders.suspend(error);
                outstanding.decrementAndGet();
            }
        });
    }

    void drain() {
        // A slow disk can release many receipts at once. Keep callback work bounded per tick.
        for (int i = 0; i < 16; i++) {
            Runnable callback = completions.poll();
            if (callback == null || failed) { return; }
            callback.run();
        }
    }

    @Override public void close() { writer.close(); }
}
