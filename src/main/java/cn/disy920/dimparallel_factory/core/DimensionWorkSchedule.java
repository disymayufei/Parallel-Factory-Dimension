package cn.disy920.dimparallel_factory.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** 由服务器线程提交一刻的任务。两项任务使用同一世界时，后者在前者结束后才进入线程池。 */
final class DimensionWorkSchedule<L> {
    private final Executor executor;
    private final Map<L, CompletableFuture<Void>> lastUser = new HashMap<>();

    DimensionWorkSchedule(Executor executor) {
        this.executor = executor;
    }

    void submit(L level, Set<L> sources, Runnable tick) {
        var dependencies = new HashSet<CompletableFuture<Void>>();
        if (lastUser.containsKey(level)) {
            dependencies.add(lastUser.get(level));
        }
        for (L source : sources) {
            if (lastUser.containsKey(source)) {
                dependencies.add(lastUser.get(source));
            }
        }
        var next = dependencies.isEmpty() ? CompletableFuture.runAsync(tick, executor)
            : CompletableFuture.allOf(dependencies.toArray(CompletableFuture<?>[]::new)).thenRunAsync(tick, executor);
        lastUser.put(level, next);
        for (L source : sources) {
            lastUser.put(source, next);
        }
    }

    void await() {
        // 所有前序任务都被各世界的末项覆盖，包括异常路径。join 不会因中断提前放行。
        CompletableFuture.allOf(lastUser.values().toArray(CompletableFuture<?>[]::new)).join();
    }
}
