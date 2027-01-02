package cn.disy920.dimparallel_factory.core;

import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import cn.disy920.dimparallel_factory.factory.FactoryLevelData;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.performance.FactoryTickMonitor;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import java.util.function.ObjLongConsumer;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

/**
 * The server alone lends out a world, at the end of a server tick or in the idle period. Before handing it out
 * again it must consume its publications, including deferred callbacks and heat samples.
 * A long tick can span several server ticks. There is no catch-up queue.
 */
public final class IndependentFactories {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static volatile IndependentFactories instance;
    // Joined workers can also wait for the server, even with independent ticks turned off.
    private static volatile ServerCalls<ServerLevel> serverCalls;

    private final MinecraftServer server;
    private final boolean background;
    private final FactoryWork<ServerLevel> work;
    private final List<ServerLevel> candidates = new ArrayList<>();
    private final Set<ServerLevel> late = new HashSet<>();
    private final Set<ServerLevel> pendingPost = new HashSet<>();
    private final List<ServerLevel> overdue = new ArrayList<>();
    private ObjLongConsumer<ServerLevel> recordTime;
    private boolean beforeCallbacks;
    private boolean reloading;
    private boolean stopping;

    private IndependentFactories(MinecraftServer server, int workers, boolean background) {
        this.background = background;
        this.server = server;
        this.work = new FactoryWork<>(DimensionTickCoordinator.getPool(), workers, serverCalls);
    }

    public static void start(MinecraftServer server) {
        serverCalls = new ServerCalls<>();
        if (!DimensionTickCoordinator.isEnabled()) {
            return;
        }
        int threads = DimensionTickCoordinator.getPool().getMaximumPoolSize();
        boolean requested = DimParallelConfig.independentFactoryTicks && server.isDedicatedServer()
            && !DimParallelConfig.isolatedFactoryTicks;
        // Idle requests need the same ownership/barrier protocol even with joined ticks.
        instance = new IndependentFactories(server, Math.max(1, threads - 1), requested && threads >= 2);
        if (!requested) {
            return;
        }
        if (threads < 2) {
            LOGGER.warn("[factory-clock] Need at least two dimension workers. Keeping joined ticks.");
            return;
        }
        FactoryPlayers.start(server);
        LOGGER.info("[factory-clock] Independent factory ticks enabled, at most {} of {} workers", threads - 1, threads);
    }

    public static boolean enabled() {
        var current = instance;
        return current != null && current.background;
    }

    public static boolean busy(ServerLevel level) {
        var current = instance;
        return current != null && current.work.busy(level);
    }

    /** A server callback can run while the joined schedule is still active, even without factories. */
    public static boolean needsWorldHandoff(ServerLevel level) {
        if (DimensionTickCoordinator.isParallelThread()) {
            return DimensionTickCoordinator.getCurrentDimension() != level;
        }
        if (Thread.currentThread() != level.getServer().getRunningThread()) {
            return true;
        }
        var calls = serverCalls;
        return busy(level) || (calls != null && calls.servicing());
    }

    public static boolean independentWorker() {
        return enabled() && FactoryWork.inWorker();
    }

    /** Keep callbacks behind their producing tick. Calls with a waiting worker need a separate path. */
    public static boolean routeServerTask(MinecraftServer server, Runnable action, boolean blocking) {
        var calls = serverCalls;
        if (calls == null || !DimensionTickCoordinator.isParallelThread() || !calls.ownedBy(server.getRunningThread())) {
            return false;
        }
        var level = DimensionTickCoordinator.getCurrentDimension();
        if (level == null || level.getServer() != server) {
            return false;
        }
        if (blocking) {
            calls.callOwner(level, action);
        } else if (action instanceof CompletableFuture.AsynchronousCompletionTask
                || action instanceof java.util.concurrent.Future<?>) {
            calls.enqueueFuture(action);
        } else if (FactoryWork.inWorker()) {
            DimensionTickCoordinator.deferToServerThread(() ->
                server.doRunTask(new TickTask(server.getTickCount(), action)));
        } else {
            return false;
        }
        return true;
    }

    public static <T> T await(CompletableFuture<T> result) {
        var calls = serverCalls;
        // Outside the server loop an ordinary joined scheduler can wait, but cannot serve calls.
        if (calls == null || (instance == null && !calls.ownedBy(Thread.currentThread()))) {
            return result.join();
        }
        return calls.await(result);
    }

    public static void lockPhysics(ReentrantLock lock) {
        var calls = serverCalls;
        if (calls == null) {
            lock.lock();
        } else {
            calls.lock(lock);
        }
    }

    /** Even when background ticks are enabled, completed worlds must pump their chunk mailboxes. */
    public static boolean mayPoll(ServerLevel level) {
        var current = instance;
        if (current == null || !current.work.busy(level)) {
            return true;
        }
        if (current.server.getRunningThread() != Thread.currentThread() || !current.work.available(level)) {
            return false;
        }
        acquire(level);
        return true;
    }

    /** Work published here must only enqueue results, never touch a second running world. */
    public static void publish(Runnable action) {
        FactoryWork.publish(action);
    }

    /** These effects must be consumed by the real server Post event before resuming the world. */
    public static void publishForPost(Runnable enqueue) {
        var current = instance;
        if (current == null || !FactoryWork.inWorker()) {
            enqueue.run();
            return;
        }
        var level = DimensionTickCoordinator.getCurrentDimension();
        FactoryWork.publish(() -> {
            enqueue.run();
            if (!current.beforeCallbacks) {
                current.pendingPost.add(level);
            }
        });
    }

    /** Ask for the next safe Post window without waiting on a busy world. Server thread only. */
    public static boolean deferWhileBusy(ResourceKey<Level> dimension) {
        var current = instance;
        var level = current == null ? null : current.server.getLevel(dimension);
        return level != null && deferWhileBusy(level);
    }

    public static boolean deferWhileBusy(ServerLevel level) {
        var current = instance;
        if (current == null || !current.work.busy(level)) {
            return false;
        }
        current.pendingPost.add(level);
        return true;
    }

    /** Keep this level in the server's world map until its last callbacks have run. */
    public static boolean pendingUnloadWork(ServerLevel level) {
        var current = instance;
        return current != null && (deferWhileBusy(level) || current.late.contains(level)
            || current.pendingPost.contains(level));
    }

    /** Called before Create reads live endpoints. All waiting happens outside the route monitor. */
    public static void acquireSuppliers(UUID network) {
        var current = instance;
        if (current != null && network != null && current.server.getRunningThread() == Thread.currentThread()
                && !current.work.empty()) {
            CreateLogisticsRoutes.LOADED.supplierLevels(network).forEach(IndependentFactories::acquire);
        }
    }

    /** Background inventory refreshes keep the last complete result until the suppliers are idle. */
    public static boolean deferNetwork(UUID network, ServerLevel reader) {
        var current = instance;
        if (current == null || network == null || current.work.empty()) {
            return false;
        }
        var sources = CreateLogisticsRoutes.LOADED.supplierLevels(network);
        boolean busy = reader != null && deferWhileBusy(reader);
        for (var source : sources) {
            busy |= deferWhileBusy(source);
        }
        // Give out-of-phase providers a joint window occasionally, without pinning a
        // healthy factory behind an overloaded one on every single round.
        if (busy && current.server.getTickCount() % 10 == 0) {
            current.pendingPost.addAll(sources);
            if (reader != null) {
                current.pendingPost.add(reader);
            }
        }
        return busy;
    }

    /** Safe for main-thread world access only. Workers must never wait for another worker. */
    public static void acquire(ServerLevel level) {
        var current = instance;
        if (current != null && current.server.getRunningThread() == Thread.currentThread()
                && current.work.busy(level) && current.work.reclaim(level)) {
            current.completed(level);
        }
    }

    private void completed(ServerLevel level) {
        if (!beforeCallbacks) {
            // A targeted read finished after this round's portal drain. Do not overtake its callbacks.
            late.add(level);
        }
    }

    static <T> CompletableFuture<T> request(ServerLevel level, Supplier<T> task) {
        return instance.work.request(level, task);
    }

    static void finishReads() {
        var current = instance;
        if (current != null) {
            current.work.finishReads();
        }
    }

    private boolean running() {
        return background && !stopping && !reloading && server.isRunning() && DimensionTickCoordinator.isEnabled()
            && DimParallelConfig.independentFactoryTicks && !server.tickRateManager().isFrozen()
            && !server.tickRateManager().isSprinting();
    }

    public static void begin(MinecraftServer server) {
        var current = instance;
        if (current == null || current.server != server) {
            return;
        }
        current.candidates.clear();
        current.late.clear();
        current.overdue.clear();
        current.pendingPost.clear();
        current.beforeCallbacks = current.background;
        current.work.finishReads();
        if (!current.background) {
            return;
        }
        current.work.collect(!current.running(), current::completed);
        FactoryPlayers.settleReady(false);
        // An empty factory can become occupied during the next Pre event. Complete the
        // previous round's callbacks before handing it back to the foreground scheduler.
        DimensionTickCoordinator.drainPortals();
    }

    public static void beforePortals(MinecraftServer server) {
        var current = instance;
        if (current != null && current.server == server && current.background) {
            current.work.collect(false, current::completed);
            FactoryPlayers.settleReady(false);
            current.beforeCallbacks = false;
        } else if (serverCalls != null) {
            // Fire-and-forget futures may have been enqueued just as the joined schedule finished.
            serverCalls.drain();
        }
    }

    private boolean eligible(ServerLevel level, Set<ServerLevel> shared) {
        return level.getLevelData() instanceof FactoryLevelData && !shared.contains(level)
            && !DimParallelConfig.mainThreadDimensions.contains(level.dimension().location())
            && !FactoryRuntime.loader(server).isClosing(level.dimension())
            && (work.simulating(level) || level.players().isEmpty() || FactoryPlayers.supported(level));
    }

    static Set<ServerLevel> sharedWorlds() {
        var sources = CreateLogisticsRoutes.LOADED.remoteSources();
        if (sources.isEmpty()) {
            return Set.of();
        }
        var shared = new HashSet<>(sources.keySet());
        sources.values().forEach(shared::addAll);
        return shared;
    }

    public static List<ServerLevel> select(MinecraftServer server, List<ServerLevel> levels) {
        var current = instance;
        if (current == null || current.server != server) {
            return levels;
        }
        current.work.finishReads();
        if (!current.background) {
            return levels;
        }
        if (current.stopping || !server.isRunning()) {
            // halt(false) can arrive in ServerTickEvent.Pre. Falling back to joined ticks
            // here would tick a just-released factory again before its final callbacks.
            stop(server);
            return levels.stream().filter(level -> !(level.getLevelData() instanceof FactoryLevelData)).toList();
        }
        if (!current.running()) {
            current.work.collect(true, current::completed);
            levels.forEach(FactoryPlayers::join);
            DimensionTickCoordinator.drainPortals();
            SableStepChanges.finishWorldEffects(server);
            levels.forEach(FactoryTickMonitor::finishBeforeResuming);
            return levels;
        }
        var shared = sharedWorlds();
        var joined = new ArrayList<ServerLevel>();
        for (var level : levels) {
            if (level.getLevelData() instanceof FactoryLevelData && FactoryRuntime.loader(server).isClosing(level.dimension())
                    && (current.work.simulating(level) || level.players().isEmpty())) {
                // An unload request must not start a fresh foreground tick while the last one drains.
                continue;
            }
            if (current.eligible(level, shared)) {
                current.candidates.add(level);
            } else {
                acquire(level);
                FactoryPlayers.join(level);
                if (level.getLevelData() instanceof FactoryLevelData) {
                    SableStepChanges.finishBeforeResuming(level);
                }
                FactoryTickMonitor.finishBeforeResuming(level);
                joined.add(level);
            }
        }
        return joined;
    }

    /** New synchronous links discovered during the overworld tick must not bypass the handoff. */
    static void reserveSources(List<ServerLevel> readers, Map<ServerLevel, Set<ServerLevel>> sources) {
        if (instance == null || sources.isEmpty()) {
            return;
        }
        for (var reader : readers) {
            for (var source : sources.getOrDefault(reader, Set.of())) {
                acquire(source);
            }
        }
    }

    public static void dispatch(MinecraftServer server, ObjLongConsumer<ServerLevel> record) {
        var current = instance;
        if (current == null || current.server != server) {
            return;
        }
        current.work.finishReads();
        if (!current.running()) {
            return;
        }
        var shared = sharedWorlds();
        var levels = current.candidates;
        current.work.collect(false, current::completed);
        FactoryPlayers.settleReady(false);
        current.recordTime = record;
        levels.sort(Comparator.comparingLong(IndependentFactories::cost).reversed());
        long submitted = System.nanoTime();
        for (var level : levels) {
            if (server.getLevel(level.dimension()) != level || !current.eligible(level, shared)
                    || current.pendingPost.contains(level)) {
                continue;
            }
            if (current.work.busy(level) || current.late.contains(level)) {
                current.work.wakeOnCompletion(level);
                current.overdue.add(level);
                continue;
            }
            current.submit(level, submitted);
        }
        levels.clear();
    }

    private void submit(ServerLevel level, long submitted) {
        FactoryPlayers.bind(level);
        long budget = server.tickRateManager().nanosecondsPerTick();
        var record = recordTime;
        work.start(level, () -> {
            long start = System.nanoTime();
            DimensionTickCoordinator.runWorker(level, Set.of(), () -> System.nanoTime() - start < budget);
            long duration = System.nanoTime() - start;
            publish(() -> {
                if (level instanceof LevelBatches.Owner owner) {
                    owner.dimparallel_factory$batches().tickCost.record(duration);
                }
                record.accept(level, duration);
                FactoryTickMonitor.recordQueue(level, start - submitted);
            });
        });
    }

    /** Only the outer wait between server ticks may admit overdue ticks, never nested chunk/save waits. */
    public static BooleanSupplier idleCheck(MinecraftServer server, BooleanSupplier finished) {
        var current = instance;
        if (current == null || current.server != server || (current.overdue.isEmpty() && current.work.empty())) {
            return finished;
        }
        return () -> {
            if (finished.getAsBoolean()) {
                return true;
            }
            current.work.calls.serveCalls();
            if (!current.overdue.isEmpty() && current.running()) {
                current.resumeAvailable();
            }
            return finished.getAsBoolean();
        };
    }

    private void resumeAvailable() {
        // Removing a candidate spends this server round's only permit. A late 101 ms tick
        // can start again at 101 ms instead of waiting for the 150 ms server boundary.
        for (int i = 0; i < overdue.size();) {
            var level = overdue.get(i);
            if (!work.available(level)) {
                i++;
                continue;
            }
            overdue.remove(i);
            acquire(level);
            FactoryPlayers.settle(level);
            if (server.getLevel(level.dimension()) != level) {
                continue;
            }
            DimensionTickCoordinator.drainPortals();
            FactoryTickMonitor.finishBeforeResuming(level);
            if (running() && !pendingPost.contains(level) && !work.busy(level)
                    && server.getLevel(level.dimension()) == level && eligible(level, sharedWorlds())) {
                submit(level, System.nanoTime());
            }
        }
    }

    private static long cost(ServerLevel level) {
        return level instanceof LevelBatches.Owner owner ? owner.dimparallel_factory$batches().tickCost.nanos() : 0;
    }

    /** Stop-the-world boundaries such as a complete save. No worker takes a lifecycle lock. */
    public static void quiesce(MinecraftServer server) {
        var current = instance;
        if (current == null || current.server != server || Thread.currentThread() != server.getRunningThread()) {
            return;
        }
        current.work.collect(true, current::completed);
    }

    // saveEverything nests saveAllChunks and individual level saves. Keep idle reads on
    // the owner across all their callbacks, even when independent ticks are disabled.
    private static final ThreadLocal<SaveScope> SAVING = new ThreadLocal<>();

    public static final class SaveScope implements AutoCloseable {
        private final MinecraftServer server;
        private final SaveScope previous;
        private final boolean preparing;

        private SaveScope(MinecraftServer server, boolean preparing) {
            this.server = server;
            previous = SAVING.get();
            this.preparing = preparing || (previous != null && previous.server == server && previous.preparing);
            SAVING.set(this);
        }

        @Override
        public void close() {
            if (previous == null) {
                SAVING.remove();
            } else {
                SAVING.set(previous);
            }
        }
    }

    public static SaveScope saving(MinecraftServer server) {
        return new SaveScope(server, false);
    }

    static boolean requiresOwner(MinecraftServer server) {
        var current = instance;
        var scope = SAVING.get();
        return current == null || current.server != server || current.stopping || current.reloading
            || (scope != null && scope.server == server);
    }

    /** A reload listener may clear shared physics tables and refill them one entry at a time. */
    public static CompletableFuture<Void> reloadResources(MinecraftServer server, Collection<String> packs,
            Supplier<CompletableFuture<Void>> reload) {
        var current = instance;
        if (current == null || current.server != server) {
            return reload.get();
        }
        if (Thread.currentThread() != server.getRunningThread()) {
            // Enter through the normal server method again. Never carry a Mixin operation across threads.
            var selected = List.copyOf(packs);
            return server.submit(() -> server.reloadResources(selected)).thenCompose(result -> result);
        }
        if (current.reloading || current.work.calls.servicing()) {
            // A worker awaiting this very reply cannot also be stopped at a reload barrier.
            return CompletableFuture.failedFuture(new IllegalStateException(
                "Cannot reload resources inside a dimension callback or another reload"));
        }
        current.reloading = true;
        try {
            quiesce(server);
            // MinecraftServer.reloadResources uses managedBlock on its owner thread. Tasks pumped by
            // that wait must also keep idle reads on the server until the listeners finish.
            return reload.get();
        } finally {
            current.reloading = false;
        }
    }

    public static void beforeSave(MinecraftServer server) {
        var current = instance;
        if (Thread.currentThread() != server.getRunningThread()) {
            return;
        }
        if (serverCalls != null && serverCalls.servicing()) {
            throw new IllegalStateException("Cannot save worlds inside a dimension worker callback");
        }
        if (current != null && current.server != server) {
            return;
        }
        var active = SAVING.get();
        if (active != null && active.server == server && active.preparing) {
            if (current != null && !current.work.empty()) {
                throw new IllegalStateException("Cannot enter a nested save while factories are still ticking");
            }
            return;
        }
        // A callback during the final drain must not hand an idle world back to a worker.
        try (var scope = new SaveScope(server, true)) {
            if (current != null) {
                quiesce(server);
                FactoryPlayers.settleReady(true);
            }
            DimensionTickCoordinator.drainBeforeSave(server);
        }
    }

    public static void stop(MinecraftServer server) {
        var current = instance;
        if (current != null) {
            if (current.server != server) {
                return;
            }
            current.stopping = true;
        }
        beforeSave(server);
    }

    static void shutdown() {
        var current = instance;
        if (current != null) {
            stop(current.server);
            FactoryPlayers.shutdown();
            instance = null;
        }
        if (serverCalls != null) {
            serverCalls.drain();
            serverCalls = null;
        }
    }
}
