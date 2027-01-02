package cn.disy920.dimparallel_factory.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** One tick. Build dependencies in world order, then run the longest ready paths first. */
final class DimensionWorkSchedule<L> {
    private static final class Job {
        final int index;
        final Runnable tick;
        final List<Job> successors = new ArrayList<>();
        int pending;
        long pathNanos;

        Job(int index, long cost, Runnable tick) {
            this.index = index;
            this.pathNanos = cost;
            this.tick = tick;
        }
    }

    private final Executor executor;
    private final int parallelism;
    private final Map<L, Job> lastUser = new HashMap<>();
    private final List<Job> jobs = new ArrayList<>();
    private final PriorityQueue<Job> ready = new PriorityQueue<>(Comparator
            .comparingLong((Job j) -> j.pathNanos).reversed().thenComparingInt(j -> j.index));
    private final CompletableFuture<Void> done = new CompletableFuture<>();
    private int workers;
    private Throwable failure;

    DimensionWorkSchedule(Executor executor, int parallelism) {
        if (parallelism < 1) {
            throw new IllegalArgumentException("No dimension workers");
        }
        this.executor = executor;
        this.parallelism = parallelism;
    }

    void submit(L level, Set<L> sources, long costNanos, Runnable tick) {
        Job job = new Job(jobs.size(), costNanos, tick);
        jobs.add(job);
        Job previous = lastUser.put(level, job);
        if (sources.isEmpty()) {
            if (previous != null) {
                dependsOn(job, previous);
            }
            return;
        }
        // A shared Create inventory must keep the original access order, even if its reader is expensive.
        var dependencies = new HashSet<Job>();
        dependencies.add(previous);
        for (L source : sources) {
            dependencies.add(lastUser.put(source, job));
        }
        dependencies.remove(null);
        dependencies.remove(job);
        for (Job dependency : dependencies) {
            dependsOn(job, dependency);
        }
    }

    private static void dependsOn(Job job, Job predecessor) {
        predecessor.successors.add(job);
        job.pending++;
    }

    void start() {
        // A short prerequisite of a long tick should start just as early as a long independent tick.
        for (int i = jobs.size() - 1; i >= 0; i--) {
            Job job = jobs.get(i);
            long tail = 0;
            for (Job successor : job.successors) {
                tail = Math.max(tail, successor.pathNanos);
            }
            job.pathNanos += tail;
            if (job.pending == 0) {
                ready.add(job);
            }
        }
        workers = Math.min(parallelism, ready.size());
        if (workers == 0) {
            done.complete(null);
            return;
        }
        launch(workers);
    }

    private void launch(int count) {
        for (int i = 0; i < count; i++) {
            try {
                executor.execute(this::drain);
            } catch (RuntimeException | Error rejected) {
                // Account for every reserved slot. Already running ticks must still finish before the join.
                retire(rejected);
            }
        }
    }

    private void drain() {
        Throwable error = null;
        try {
            while (true) {
                Job job;
                synchronized (this) {
                    job = ready.poll();
                    if (job == null) {
                        // Release this slot before a concurrent completion checks available parallelism.
                        retire(error);
                        return;
                    }
                }
                try {
                    job.tick.run();
                } catch (Throwable cause) {
                    // Leave dependent jobs blocked. Other independent worlds can finish normally.
                    if (error == null) {
                        error = cause;
                    }
                    continue;
                }
                if (!job.successors.isEmpty()) {
                    launch(unlock(job));
                }
            }
        } catch (Throwable unexpected) {
            retire(unexpected);
        }
    }

    private synchronized int unlock(Job job) {
        int added = 0;
        for (Job next : job.successors) {
            if (--next.pending == 0) {
                ready.add(next);
                added++;
            }
        }
        // This worker can take one of the new jobs itself.
        int extra = Math.min(parallelism - workers, Math.max(0, added - 1));
        workers += extra;
        return extra;
    }

    private synchronized void retire(Throwable error) {
        if (failure == null) {
            failure = error;
        }
        if (--workers == 0) {
            if (failure == null) {
                done.complete(null);
            } else {
                done.completeExceptionally(failure);
            }
        }
    }

    void await() {
        IndependentFactories.await(done);
    }
}
