/*
 * Parallel Factory Dimension
 * 上游项目：minecraft-multicore-mod v1.7.0
 * https://github.com/miaotiao-lin/minecraft-multicore-mod/tree/v1.7.0
 * Copyright (c) 2026 MiaoTiao
 *
 * SPDX-License-Identifier: MIT AND GPL-3.0-only
 * 上游代码沿用 MIT 许可证；NeoForge 移植修改仅使用 GPL-3.0。
 * 原始授权及免责声明见 META-INF/MIT-LICENSE.txt。
 */

package cn.disy920.dimparallel_factory.core;

import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import cn.disy920.dimparallel_factory.factory.FactoryLevelData;
import com.mojang.logging.LogUtils;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.concurrent.CompletableFuture;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.minecraft.CrashReport;
import net.minecraft.ReportedException;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;
import org.jetbrains.annotations.Nullable;

public final class DimensionTickCoordinator {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static volatile boolean c2meThreadingGuardLoaded;
	private static volatile boolean serverFeaturesEnabled = false;

	/**
	 * Only our pool dispatches parallel ticks and idle-level requests. Check
	 * thread identity before looking up the current level on the hot read path.
	 * A pool thread between tasks has no level and must not be treated as active.
	 */
	private static final class DimensionWorker extends Thread {
		DimensionWorker(Runnable task) {
			super(task, "dim-parallel-worker");
			setDaemon(true);
		}
	}

	private static final ThreadLocal<Boolean> IDLE_LEVEL_TASK = new ThreadLocal<>();
	private static final ThreadLocal<ServerLevel> CURRENT_DIMENSION = new ThreadLocal<>();
	private static final ThreadLocal<Set<ServerLevel>> LOGISTICS_SOURCES = new ThreadLocal<>();
	private static final AtomicReference<ThreadPoolExecutor> POOL = new AtomicReference<>();
	private static final ConcurrentHashMap<ServerLevel, ConcurrentLinkedQueue<Runnable>> HANDOFF_QUEUES = new ConcurrentHashMap<>();
	private static final ConcurrentLinkedQueue<Runnable> PORTAL_QUEUE = new ConcurrentLinkedQueue<>();

	private DimensionTickCoordinator() {
	}

	public static boolean isParallelThread() {
		return Thread.currentThread() instanceof DimensionWorker && CURRENT_DIMENSION.get() != null;
	}

	public static boolean isSimulatingOnWorker() {
		return isParallelThread() && !Boolean.TRUE.equals(IDLE_LEVEL_TASK.get());
	}

	public static @Nullable ServerLevel getCurrentDimension() {
		return CURRENT_DIMENSION.get();
	}

	/** Login, logout and respawn can mutate the server's UUID map while another world is tracking. */
	public static @Nullable ServerPlayer trackedPlayerOnWorker(ServerLevel level, UUID id) {
		if (CURRENT_DIMENSION.get() != level) {
			return null;
		}
		return level.getPlayerByUUID(id) instanceof ServerPlayer player
			&& player.serverLevel() == level && player.connection != null ? player : null;
	}

	public static boolean hasLogisticsAccess(Level target) {
		var sources = LOGISTICS_SOURCES.get();
		return sources != null && sources.contains(target);
	}

	public static boolean isEnabled() {
		return serverFeaturesEnabled && CompatibilityPolicy.allowParallelTicking(DimParallelConfig.enabled, c2meThreadingGuardLoaded);
	}

	public static boolean serverFeaturesEnabled() { return serverFeaturesEnabled; }

	public static void configureServer(boolean dedicated) {
		serverFeaturesEnabled = dedicated || DimParallelConfig.enabledInSingleplayer;
		LOGGER.info("[dimparallel_factory] server features {} (dedicated={})", serverFeaturesEnabled ? "enabled" : "disabled", dedicated);
	}

	public static void setC2meThreadingGuardLoaded(boolean loaded) {
		c2meThreadingGuardLoaded = loaded;
		if (loaded) {
			LOGGER.warn("[dimparallel_factory] C2ME threading checks detected; parallel dimension ticking is disabled to prevent a crash. Server ticks will remain serial.");
		}
	}

	public static void shutdown() {
		IndependentFactories.shutdown();
		serverFeaturesEnabled = false;
		ThreadPoolExecutor pool = POOL.getAndSet(null);
		if (pool != null) {
			pool.shutdown();
		}
		HANDOFF_QUEUES.clear();
		CreateLogisticsRoutes.LOADED.clear();
		PORTAL_QUEUE.clear();
		CURRENT_DIMENSION.remove();
	}

	public static boolean shouldDeferTo(final ServerLevel destination) {
		if (!isParallelThread()) {
			return false;
		}
		ServerLevel current = CURRENT_DIMENSION.get();
		return current != null && current != destination;
	}

	public static void deferTo(final ServerLevel destination, final Runnable action) {
		// Publish under the same per-world map operation that retires an empty queue.
		// A producer must not append to a queue after the owner detached it.
		FactoryWork.publish(() -> HANDOFF_QUEUES.compute(destination, (level, existing) -> {
			var queue = existing == null ? new ConcurrentLinkedQueue<Runnable>() : existing;
			queue.add(action);
			return queue;
		}));
	}

	/** No dimension worker is running here. A world being saved or closed may never get another tick. */
	static void drainBeforeSave(net.minecraft.server.MinecraftServer server) {
		// Any callback can publish back to an earlier phase, including an already visited world.
		boolean progressed;
		do {
			drainPortals();
			SableStepChanges.finishWorldEffects(server);
			progressed = false;
			for (var level : List.copyOf(HANDOFF_QUEUES.keySet())) {
				if (level.getServer() == server && server.getLevel(level.dimension()) == level) {
					drain(level);
					progressed = true;
				}
			}
		} while (!PORTAL_QUEUE.isEmpty() || SableStepChanges.hasWorldEffects(server)
			|| (progressed && !HANDOFF_QUEUES.isEmpty()));
	}

	public static void drain(final ServerLevel level) {
		ConcurrentLinkedQueue<Runnable> q = HANDOFF_QUEUES.get(level);
		if (q == null) {
			return;
		}

		Runnable action;
		while ((action = q.poll()) != null) {
			try {
				action.run();
			} catch (Throwable t) {
				CrashReport report = CrashReport.forThrowable(t, "Exception applying deferred cross-dimension transfer");
				level.fillReportDetails(report);
				throw new ReportedException(report);
			}
		}
		HANDOFF_QUEUES.computeIfPresent(level, (key, current) ->
			current == q && current.isEmpty() ? null : current);
	}

	/**
	 * 调用线程为维度工作线程、且当前操作必须由服务器主线程完成时，返回 true。
	 * <p>这些操作会改写<em>服务器主线程</em>管理的数据。{@code Entity.changeDimension} 会修改目标维度的实体表和区块映射，创建传送门会遍历方块更新。原版只在服务器主线程执行这些操作。
	 */
	public static boolean shouldDeferToServerThread() {
		// 这些操作会修改服务器主线程管理的目标维度实体表和区块映射，因此必须延迟执行。
		// 若允许配置为在工作线程上立即执行，跨线程写入可能破坏世界数据。
		return isParallelThread();
	}

	public static void deferToServerThread(final Runnable action) {
		FactoryWork.publish(() -> PORTAL_QUEUE.add(action));
	}

	public static void drainPortals() {
		Runnable action;
		while ((action = PORTAL_QUEUE.poll()) != null) {
			try {
				action.run();
			} catch (Throwable t) {
				// 与 drain() 一样，将异常封装为 CrashReport。这样延迟传送失败时能记录上下文，避免 tickChildren 只留下异常堆栈。
				CrashReport report = CrashReport.forThrowable(t, "Exception replaying deferred portal action on server thread");
				ServerLevel dim = CURRENT_DIMENSION.get();
				if (dim != null) {
					dim.fillReportDetails(report);
				}
				throw new ReportedException(report);
			}
		}
	}

	/**
	 * 在工作线程上更新指定的非主世界维度，等待所有任务完成后返回。
	 * <p>调用前，调用方须先在服务器主线程完成主世界本刻更新，因此 {@code levels} 只包含其他维度。
	 */
	public static void tickLevels(final List<ServerLevel> levels, final BooleanSupplier haveTime) {
		tickLevelsTimed(levels, haveTime);
	}

	public record TickTimes(long[] executionNanos, long[] queueNanos) {}

	/** 按输入顺序记录各任务的执行耗时和在工作队列中的等待时间。 */
	public static TickTimes tickLevelsTimed(final List<ServerLevel> levels, final BooleanSupplier haveTime) {
		int count = levels.size();
		long[] elapsed = new long[count];
		long[] queued = new long[count];
		var mainThreadDimensions = DimParallelConfig.mainThreadDimensions;
		boolean parallel = isEnabled();
		boolean isolated = DimParallelConfig.isolatedFactoryTicks;
		var shared = isolated ? IndependentFactories.sharedWorlds() : Set.<ServerLevel>of();
		boolean[] worker = new boolean[count];
		int workerCount = 0;
		IndependentFactories.finishReads();
		for (int i = 0; i < count; i++) {
			ServerLevel level = levels.get(i);
			if (parallel && !mainThreadDimensions.contains(level.dimension().location())
					&& (!isolated || isolatedCandidate(level, shared))) {
				worker[i] = true;
				workerCount++;
				continue;
			}
			// 先完成需要跨维度读取或写入的维度，再启动其他维度，保证远端库存此时无人并发修改。
			elapsed[i] = tickOnOwner(level, haveTime);
		}
		// A foreground tick can bring a player or a new cross-world route into a
		// candidate. Finalize the set before handing out any world to the pool.
		if (isolated) {
			boolean changed;
			do {
				changed = false;
				shared = IndependentFactories.sharedWorlds();
				for (int i = 0; i < count; i++) {
					if (worker[i] && !isolatedCandidate(levels.get(i), shared)) {
						worker[i] = false;
						workerCount--;
						changed = true;
						elapsed[i] = tickOnOwner(levels.get(i), haveTime);
					}
				}
			} while (changed && workerCount > 0);
		}
		IndependentFactories.finishReads();
		if (workerCount == 0) {
			return new TickTimes(elapsed, queued);
		}

		var pool = getPool();
		var schedule = new DimensionWorkSchedule<ServerLevel>(pool, pool.getMaximumPoolSize());
		var remoteSources = CreateLogisticsRoutes.LOADED.remoteSources();
		IndependentFactories.reserveSources(levels, remoteSources);
		final long submitted = System.nanoTime();

		for (int i = 0; i < count; i++) {
			final int index = i;
			final ServerLevel level = levels.get(i);
			if (!worker[i]) {
				continue;
			}
			var batches = level instanceof LevelBatches.Owner owner ? owner.dimparallel_factory$batches() : null;
			long estimate = batches == null ? 0 : batches.tickCost.nanos();
			var sources = remoteSources.getOrDefault(level, Set.of());
			schedule.submit(level, sources, estimate, () -> {
				long start = System.nanoTime();
				queued[index] = Math.max(0, start - submitted);
				try {
					runWorker(level, sources, haveTime);
				} finally {
					elapsed[index] = System.nanoTime() - start;
					if (batches != null) {
						batches.tickCost.record(elapsed[index]);
					}
				}
			});
		}

		schedule.start();
		try {
			schedule.await();
		} catch (CompletionException e) {
			if (e.getCause() instanceof ReportedException report) {
				throw report;
			}
			throw e;
		}
		return new TickTimes(elapsed, queued);
	}

	private static boolean isolatedCandidate(ServerLevel level, Set<ServerLevel> shared) {
		return level.getLevelData() instanceof FactoryLevelData && level.players().isEmpty() && !shared.contains(level);
	}

	private static long tickOnOwner(ServerLevel level, BooleanSupplier haveTime) {
		IndependentFactories.acquire(level);
		CURRENT_DIMENSION.set(level);
		long start = System.nanoTime();
		try {
			tickLevel(level, haveTime);
			return System.nanoTime() - start;
		} finally {
			CURRENT_DIMENSION.remove();
		}
	}

	static void runWorker(ServerLevel level, Set<ServerLevel> sources, BooleanSupplier haveTime) {
		CURRENT_DIMENSION.set(level);
		LOGISTICS_SOURCES.set(sources);
		try {
			if (FactoryWork.inWorker()) {
				// A busy factory may span the entire server idle period. Give its own chunk
				// preparation and light queues a bounded turn even when the server never polls it.
				var chunks = level.getChunkSource();
				// A newly forced chunk can queue thousands of small preparation tasks. With
				// 100 ms factory ticks a fixed 64-task quota can leave it unusable for seconds.
				int pending = chunks.getPendingTasksCount();
				int quota = Math.clamp(pending, 64, 1024);
				long start = System.nanoTime();
				long allowance = pending > 64 ? 2_000_000L : 1_000_000L;
				for (int i = 0; i < quota && System.nanoTime() - start < allowance && chunks.pollTask(); i++) {
					// pollTask executes one ready task and never waits for a future.
				}
				FactoryPlayers.applyLocal(level, false);
			}
			tickLevel(level, haveTime);
			if (FactoryWork.inWorker()) {
				FactoryPlayers.applyLocal(level, true);
			}
		} catch (Throwable t) {
			CrashReport report = CrashReport.forThrowable(t, "Exception ticking world");
			level.fillReportDetails(report);
			throw new ReportedException(report);
		} finally {
			try {
				WorkerChunkReads.finishTick();
				if (level instanceof LevelBatches.Owner owner) {
					owner.dimparallel_factory$batches().endTick();
				}
			} finally {
				LOGISTICS_SOURCES.remove();
				CURRENT_DIMENSION.remove();
			}
		}
	}

	public static void tickLevel(final ServerLevel level, final BooleanSupplier haveTime) {
		net.neoforged.neoforge.event.EventHooks.fireLevelTickPre(level, haveTime);
		level.tick(haveTime);
		net.neoforged.neoforge.event.EventHooks.fireLevelTickPost(level, haveTime);
	}

	public static LevelChunk emptyChunkFor(final Level level, final int x, final int z) {
		return WorkerChunkReads.empty(level, x, z);
	}

	/** Called by the order coordinator after the world tasks have finished. A world task never waits on this pool. */
	public static <T> T onIdleLevel(ServerLevel level, Supplier<T> work) {
		if (getCurrentDimension() == level) {
			return work.get();
		}
		var result = submitIdleLevel(level, work);
		try {
			return IndependentFactories.await(result);
		} finally {
			IndependentFactories.acquire(level);
		}
	}

	public static boolean usesIdleWorker(ServerLevel level) {
		return isEnabled() && !DimParallelConfig.isolatedFactoryTicks && level.dimension() != Level.OVERWORLD
			&& !IndependentFactories.requiresOwner(level.getServer())
			&& !DimParallelConfig.mainThreadDimensions.contains(level.dimension().location());
	}

	public static <T> CompletableFuture<T> submitIdleLevel(ServerLevel level, Supplier<T> work) {
		if (!level.getServer().isSameThread()) {
			throw new IllegalStateException("Only the server can dispatch a new idle level task");
		}
		if (!usesIdleWorker(level)) {
			IndependentFactories.acquire(level);
			var previous = CURRENT_DIMENSION.get();
			CURRENT_DIMENSION.set(level);
			try {
				return CompletableFuture.completedFuture(work.get());
			} finally {
				if (previous == null) { CURRENT_DIMENSION.remove(); }
				else { CURRENT_DIMENSION.set(previous); }
			}
		}
		Supplier<T> request = () -> {
			CURRENT_DIMENSION.set(level);
			IDLE_LEVEL_TASK.set(true);
			try {
				return work.get();
			} finally {
				IDLE_LEVEL_TASK.remove();
				try {
					WorkerChunkReads.finishTick();
					if (level instanceof LevelBatches.Owner owner) {
						owner.dimparallel_factory$batches().endTick();
					}
				} finally {
					CURRENT_DIMENSION.remove();
				}
			}
		};
		return IndependentFactories.request(level, request);
	}

	static ThreadPoolExecutor getPool() {
		ThreadPoolExecutor existing = POOL.get();
		if (existing != null) {
			return existing;
		}

		int cores = Runtime.getRuntime().availableProcessors();
		// -1 表示自动分配。独立服务器可将全部核心用于维度工作线程。
		// 单人游戏还要给渲染、区块构建和 I/O 留出两个核心，以免帧率下降。
		int reserved = FMLEnvironment.dist == Dist.CLIENT ? 2 : 0;
		int desired = DimParallelConfig.maxThreads > 0
			? DimParallelConfig.maxThreads
			: Math.max(1, cores - reserved);
		ThreadPoolExecutor created = new ThreadPoolExecutor(desired, desired, 0L, TimeUnit.MILLISECONDS,
				new LinkedBlockingQueue<>(), DimensionWorker::new);
		if (POOL.compareAndSet(null, created)) {
			LOGGER.info("[dimparallel_factory] Started worker pool with {} threads", desired);
			return created;
		}

		created.shutdown();
		return POOL.get();
	}

}



