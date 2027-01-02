package cn.disy920.dimparallel_factory.core;

import com.mojang.logging.LogUtils;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;

/** Only the server may answer a dimension worker. Never pump the general server queue during a tick. */
final class ServerCalls<K> {
    private record Call<K>(K yielded, Runnable action) {}
    private final ConcurrentLinkedQueue<Call<K>> calls = new ConcurrentLinkedQueue<>();
    private final Thread owner = Thread.currentThread();
    private Call<K> servicing;

    boolean ownedBy(Thread thread) {
        return thread == owner;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Only the server can answer dimension workers");
        }
    }

    boolean servicing() {
        return servicing != null;
    }

    boolean yielded(K key) {
        return servicing != null && key.equals(servicing.yielded);
    }

    // Only executeBlocking guarantees the worker has stopped touching its world.
    void callOwner(K key, Runnable action) {
        if (Thread.currentThread() == owner) {
            throw new IllegalStateException("The server cannot wait on its own callback");
        }
        var reply = new CompletableFuture<Void>();
        calls.add(new Call<>(key, () -> {
            try {
                action.run();
                reply.complete(null);
            } catch (Throwable error) {
                reply.completeExceptionally(error);
            }
        }));
        LockSupport.unpark(owner);
        reply.join();
    }

    void enqueueFuture(Runnable action) {
        calls.add(new Call<>(null, action));
        LockSupport.unpark(owner);
    }

    void serveCalls() {
        checkOwner();
        if (servicing != null) {
            return;
        }
        for (int n = 0; n < 64; n++) {
            Call<K> next = calls.poll();
            if (next == null) {
                return;
            }
            servicing = next;
            try {
                next.action.run();
            } catch (Exception failure) {
                // Like BlockableEventLoop, isolate task exceptions. A custom Future.run/done
                // can throw outside the usual result handling while other workers still wait.
                if (next.action instanceof Future<?> future) {
                    try {
                        if (!future.isDone()) {
                            future.cancel(false);
                        }
                    } catch (Exception cancellation) {
                        if (cancellation != failure) {
                            failure.addSuppressed(cancellation);
                        }
                    }
                }
                LogUtils.getLogger().error("Error executing dimension worker task on the server", failure);
            } finally {
                servicing = null;
            }
        }
    }

    void drain() {
        checkOwner();
        if (servicing != null) {
            throw new IllegalStateException("Cannot drain nested dimension calls");
        }
        while (!calls.isEmpty()) {
            serveCalls();
        }
    }

    <T> T await(CompletableFuture<T> result) {
        checkOwner();
        if (result.isDone()) {
            return result.join();
        }
        if (servicing != null) {
            throw new IllegalStateException("A dimension callback cannot wait for another active world");
        }
        result.whenComplete((unused, error) -> LockSupport.unpark(owner));
        boolean interrupted = false;
        try {
            while (!result.isDone()) {
                serveCalls();
                if (calls.isEmpty() && !result.isDone()) {
                    LockSupport.park(this);
                    interrupted |= Thread.interrupted();
                }
            }
            return result.join();
        } finally {
            if (interrupted) {
                owner.interrupt();
            }
        }
    }

    /** The lock holder can itself be waiting for a server reply. Only the owner needs a timed wait. */
    void lock(ReentrantLock lock) {
        if (Thread.currentThread() != owner) {
            lock.lock();
            return;
        }
        if (lock.tryLock()) {
            return;
        }
        if (servicing != null) {
            throw new IllegalStateException("Cannot re-enter a worker's physics tick from a server callback");
        }
        boolean interrupted = false;
        try {
            for (;;) {
                serveCalls();
                try {
                    if (lock.tryLock(1, TimeUnit.MILLISECONDS)) {
                        return;
                    }
                } catch (InterruptedException ignored) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                owner.interrupt();
            }
        }
    }
}
