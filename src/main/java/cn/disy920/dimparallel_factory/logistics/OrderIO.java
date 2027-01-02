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
    final OrderDispatch dispatch;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(Thread.ofPlatform()
        .daemon().name("Factory order storage").factory());
    private final ConcurrentLinkedQueue<Runnable> completions = new ConcurrentLinkedQueue<>();
    private record Pulse(CompoundTag data, Consumer<CompoundTag> done) {}
    private final ConcurrentLinkedQueue<Pulse> pulses = new ConcurrentLinkedQueue<>();
    private final AtomicInteger playerWrites = new AtomicInteger();
    private int pulseWrites;
    private boolean expiring;
    private long tick;
    private boolean closing;
    private final ExecutorService shipments = Executors.newFixedThreadPool(4, Thread.ofPlatform()
        .daemon().name("Factory shipment storage ", 0).factory());
    private final AtomicInteger outstanding = new AtomicInteger();
    private volatile boolean failed;

    OrderIO(CreateOrderJournal journal) {
        this.journal = journal;
        this.dispatch = new OrderDispatch(journal.pendingOrders());
    }
    private static final int MAX_PENDING = 64;
    boolean busy() { return outstanding.get() >= MAX_PENDING; }

    synchronized boolean enqueueOrder(CompoundTag data, Consumer<CompoundTag> done) {
        if (closing || failed || data.contains("state") || data.contains("id") || data.contains("gauge")
                || data.contains("contents") || !dispatch.acquire(data)) { return false; }
        boolean accepted = false;
        try {
            Consumer<CompoundTag> receive = record -> {
                dispatch.accepted(record);
                done.accept(record);
            };
            if (data.getBoolean("redstone")) {
                accepted = pulses.add(new Pulse(data, receive));
            } else {
                accepted = trySubmit(j -> j.get(j.enqueue(data)), receive);
            }
            return accepted;
        } finally {
            if (!accepted) { dispatch.rejected(data); }
        }
    }

    <T> boolean trySubmit(Task<T> work, Consumer<T> done) {
        int previous = playerWrites.getAndUpdate(n -> n < MAX_PENDING ? n + 1 : n);
        if (previous >= MAX_PENDING) { return false; }
        submit(work, value -> {
            playerWrites.decrementAndGet();
            done.accept(value);
        });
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
        tick++;
        dispatch.advance();
        // A slow disk can release many receipts at once. Keep callback work bounded per tick.
        for (int i = 0; i < 16; i++) {
            Runnable callback = completions.poll();
            if (failed) { return; }
            if (callback == null) { break; }
            callback.run();
        }
        // Bound the pulse backlog in the writer independently of player admissions.
        long now = tick;
        while (pulseWrites < 8 && !pulses.isEmpty()) {
            var pulse = pulses.remove();
            pulseWrites++;
            submit(j -> j.get(pulse.data().contains("owner") ? j.enqueue(pulse.data()) : j.enqueuePulse(pulse.data(), now)), record -> {
                pulseWrites--;
                pulse.done().accept(record);
            });
        }
        if (!expiring && now % 20 == 0) {
            expiring = true;
            submit(j -> { j.persistPulses(now - 20); return true; }, ignored -> expiring = false);
        }
    }

    @Override public void close() {
        synchronized (this) { closing = true; }
        // Level ticks have stopped. Persist remaining accepted pulses for recovery at next startup.
        Pulse pulse;
        while ((pulse = pulses.poll()) != null) {
            var data = pulse.data();
            submit(j -> j.enqueue(data), ignored -> {});
        }
        writer.close();
        shipments.close();
        if (!failed) {
            try {
                journal.persistPulses(Long.MAX_VALUE);
            } catch (IOException error) {
                CreateOrders.suspend(error);
            }
        }
    }
}
