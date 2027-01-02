package cn.disy920.dimparallel_factory.freight;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bounded write-behind for already withdrawn, unsnapshotted plain belt items only.
 * Nothing in the writer references a live level or inventory. Each handoff has an independent
 * completion and is deliverable only after a successful forced write of its entire group.
 */
final class BeltWriteBuffer implements AutoCloseable {
    interface Sink { void write(List<FreightAdmissions.Withdrawal> rows) throws IOException; }
    private final Sink sink;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(
        Thread.ofPlatform().name("factory-belt-save").daemon().factory());
    private final ArrayList<FreightAdmissions.Withdrawal> waiting = new ArrayList<>();
    private int waitingItems;
    private int outstanding;
    private CompletableFuture<Void> tail = CompletableFuture.completedFuture(null);
    private boolean closed;
    private Throwable failure;

    BeltWriteBuffer(Sink sink) { this.sink = sink; }

    /** Count actual item units, including any batch inside force(). Never split an atomic belt pass. */
    static int units(List<FreightAdmissions.Withdrawal> rows) {
        int count = 0;
        for (var row : rows) {
            var tag = row.entry().tag();
            var stack = tag.getCompound("stack");
            int amount = BeltDebits.count(stack);
            if (tag.contains(BeltDebits.SOURCE) || !stack.getString("id").startsWith("minecraft:")
                    || stack.contains("components") || amount <= 0 || amount > FreightFrames.BATCH_LIMIT - count) {
                return 0;
            }
            count += amount;
        }
        return count;
    }

    /** Null means leave the whole pass on the original synchronous path. No timer or fill wait. */
    synchronized CompletableFuture<Void> offer(List<FreightAdmissions.Withdrawal> rows, int limit) throws IOException {
        if (closed || failure != null) { throw new IOException("Belt storage unavailable", failure); }
        int units = units(rows);
        if (units == 0 || limit <= 0 || units + outstanding > Math.min(limit, FreightFrames.BATCH_LIMIT)) { return null; }
        boolean schedule = waiting.isEmpty();
        outstanding += units;
        waitingItems += units;
        waiting.addAll(rows);
        if (schedule) {
            tail = new CompletableFuture<>();
            writer.execute(this::flushGroup);
        }
        return tail;
    }

    private void flushGroup() {
        List<FreightAdmissions.Withdrawal> rows;
        int count;
        CompletableFuture<Void> committed;
        Throwable error;
        synchronized (this) {
            rows = List.copyOf(waiting);
            count = waitingItems;
            waiting.clear();
            waitingItems = 0;
            committed = tail;
            error = failure;
        }
        if (error == null) {
            try {
                sink.write(rows);
            } catch (Throwable problem) {
                error = problem;
            }
        }
        synchronized (this) {
            outstanding -= count;
            failure = error;
        }
        if (error == null) { committed.complete(null); }
        else { committed.completeExceptionally(error); }
    }

    /** Only at a joined full-save or stop boundary. Never wait while holding the buffer lock. */
    void flush() throws IOException {
        CompletableFuture<Void> pending;
        synchronized (this) { pending = tail; }
        try { pending.join(); }
        catch (CompletionException error) { throw new IOException("Belt admission failed", error.getCause()); }
    }

    @Override public void close() {
        synchronized (this) { closed = true; }
        writer.close();
    }
}
