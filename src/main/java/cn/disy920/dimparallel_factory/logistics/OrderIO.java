package cn.disy920.dimparallel_factory.logistics;

import cn.disy920.dimparallel_factory.freight.CreateOrderJournal;
import java.io.IOException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;

/** FIFO for admission and management. Independent shipment files may be persisted concurrently. */
final class OrderIO implements AutoCloseable {
    interface Task<T> { T run(CreateOrderJournal journal) throws IOException; }

    private final CreateOrderJournal journal;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(Thread.ofPlatform()
        .daemon().name("Factory order storage").factory());
    private final ConcurrentLinkedQueue<Runnable> completions = new ConcurrentLinkedQueue<>();
    // Each waiting pulse already holds one of the server's outstanding order permits.
    private record Pulse(Task<CompoundTag> write, Consumer<CompoundTag> done) {}
    private final ConcurrentLinkedQueue<Pulse> pulses = new ConcurrentLinkedQueue<>();
    private final ExecutorService shipments = Executors.newFixedThreadPool(4, Thread.ofPlatform()
        .daemon().name("Factory shipment storage ", 0).factory());
    private final AtomicInteger outstanding = new AtomicInteger();
    private volatile boolean failed;

    OrderIO(CreateOrderJournal journal) { this.journal = journal; }
    private static final int MAX_PENDING = 64;
    boolean busy() { return outstanding.get() >= MAX_PENDING; }

    boolean enqueueOrder(CompoundTag data, Consumer<CompoundTag> done) {
        Task<CompoundTag> write = j -> j.get(j.enqueue(data));
        if (data.getBoolean("redstone")) {
            pulses.add(new Pulse(write, done));
            return true;
        }
        return trySubmit(write, done);
    }

    <T> boolean trySubmit(Task<T> work, Consumer<T> done) {
        int previous = outstanding.getAndUpdate(n -> n < MAX_PENDING ? n + 1 : n);
        if (previous >= MAX_PENDING) { return false; }
        schedule(writer, work, done);
        return true;
    }

    <T> void submit(Task<T> work, Consumer<T> done) {
        outstanding.incrementAndGet();
        schedule(writer, work, done);
    }

    <T> void shipment(Task<T> work, Consumer<T> done) {
        outstanding.incrementAndGet();
        schedule(shipments, work, done);
    }

    <T> void whenReady(java.util.concurrent.CompletableFuture<T> read, Consumer<T> done) {
        // The future owns no live world data. Late completions after shutdown stay in this session.
        read.whenComplete((value, error) -> completions.add(() -> {
            if (error != null) { throw new java.util.concurrent.CompletionException(error); }
            done.accept(value);
        }));
    }

    private <T> void schedule(ExecutorService executor, Task<T> work, Consumer<T> done) {
        executor.execute(() -> {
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
            if (failed) { return; }
            if (callback == null) { break; }
            callback.run();
        }
        // Only the server thread consumes pulses. Remove each pulse after the writer accepts it.
        Pulse pulse;
        while ((pulse = pulses.peek()) != null && trySubmit(pulse.write(), pulse.done())) {
            pulses.remove();
        }
    }

    @Override public void close() {
        // Level ticks have stopped. Persist remaining accepted pulses for recovery at next startup.
        Pulse pulse;
        while ((pulse = pulses.poll()) != null) {
            submit(pulse.write(), pulse.done());
        }
        writer.close();
        shipments.close();
    }
}
