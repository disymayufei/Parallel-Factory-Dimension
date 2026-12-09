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
import com.mojang.logging.LogUtils;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;
import org.jetbrains.annotations.Nullable;

public final class DimensionTickCoordinator {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static volatile boolean c2meThreadingGuardLoaded;
	private static volatile boolean serverFeaturesEnabled = false;

	private static final ThreadLocal<Boolean> PARALLEL_WORKER = ThreadLocal.withInitial(() -> Boolean.FALSE);
	private static final ThreadLocal<Boolean> IDLE_LEVEL_TASK = new ThreadLocal<>();
	private static final ThreadLocal<ServerLevel> CURRENT_DIMENSION = new ThreadLocal<>();
	private static final ThreadLocal<Set<ServerLevel>> LOGISTICS_SOURCES = new ThreadLocal<>();
	private static final AtomicReference<ExecutorService> POOL = new AtomicReference<>();
	private static final ConcurrentHashMap<ServerLevel, ConcurrentLinkedQueue<Runnable>> HANDOFF_QUEUES = new ConcurrentHashMap<>();
	private static final ConcurrentLinkedQueue<Runnable> PORTAL_QUEUE = new ConcurrentLinkedQueue<>();

	private DimensionTickCoordinator() {
	}

	public static boolean isParallelThread() {
		return PARALLEL_WORKER.get();
	}

	public static boolean isSimulatingOnWorker() {
		return isParallelThread() && !Boolean.TRUE.equals(IDLE_LEVEL_TASK.get());
	}

	public static @Nullable ServerLevel getCurrentDimension() {
		return CURRENT_DIMENSION.get();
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
		serverFeaturesEnabled = false;
		ExecutorService pool = POOL.getAndSet(null);
		if (pool != null) {
			pool.shutdown();
		}
		HANDOFF_QUEUES.clear();
		CreateLogisticsRoutes.LOADED.clear();
		PORTAL_QUEUE.clear();
		CURRENT_DIMENSION.remove();
		PARALLEL_WORKER.remove();
	}

	public static boolean shouldDeferTo(final ServerLevel destination) {
		if (!isParallelThread()) {
			return false;
		}
		ServerLevel current = CURRENT_DIMENSION.get();
		return current != null && current != destination;
	}

	public static void deferTo(final ServerLevel destination, final Runnable action) {
		HANDOFF_QUEUES.computeIfAbsent(destination, k -> new ConcurrentLinkedQueue<>()).add(action);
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
	}

	/**
	 * 调用线程为维度工作线程、且当前操作必须由服务器主线程完成时，返回 true。
	 * <p>这些操作会改写<em>服务器主线程</em>管理的数据。{@code Entity.changeDimension} 会修改目标维度的实体表和区块映射，创建传送门会遍历方块更新。原版只在服务器主线程执行这些操作。
	 */
	public static boolean shouldDeferToServerThread() {
		// 这些操作会修改服务器主线程管理的目标维度实体表和区块映射，因此必须延迟执行。
		// 若允许配置为在工作线程上立即执行，跨线程写入可能破坏世界数据。
		return PARALLEL_WORKER.get();
	}

	public static void deferToServerThread(final Runnable action) {
		PORTAL_QUEUE.add(action);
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
		int workerCount = 0;
		for (int i = 0; i < count; i++) {
			ServerLevel level = levels.get(i);
			if (parallel && !mainThreadDimensions.contains(level.dimension().location())) {
				workerCount++;
				continue;
			}
			// 先完成需要跨维度读取或写入的维度，再启动其他维度，保证远端库存此时无人并发修改。
			CURRENT_DIMENSION.set(level);
			long start = System.nanoTime();
			try {
				tickLevel(level, haveTime);
			} finally {
				elapsed[i] = System.nanoTime() - start;
				CURRENT_DIMENSION.remove();
			}
		}
		if (workerCount == 0) {
			return new TickTimes(elapsed, queued);
		}

		var schedule = new DimensionWorkSchedule<ServerLevel>(getPool());
		var remoteSources = CreateLogisticsRoutes.LOADED.remoteSources();

		for (int i = 0; i < count; i++) {
			final int index = i;
			final ServerLevel level = levels.get(i);
			if (mainThreadDimensions.contains(level.dimension().location())) {
				continue;
			}
			final long submitted = System.nanoTime();
			var sources = remoteSources.getOrDefault(level, Set.of());
			schedule.submit(level, sources, () -> {
				long start = System.nanoTime();
				queued[index] = Math.max(0, start - submitted);
				PARALLEL_WORKER.set(Boolean.TRUE);
				CURRENT_DIMENSION.set(level);
				LOGISTICS_SOURCES.set(sources);
				try {
					tickLevel(level, haveTime);
				} catch (Throwable t) {
					CrashReport report = CrashReport.forThrowable(t, "Exception ticking world");
					level.fillReportDetails(report);
					throw new ReportedException(report);
				} finally {
					elapsed[index] = System.nanoTime() - start;
					WorkerChunkReads.finishTick();
					LOGISTICS_SOURCES.remove();
					CURRENT_DIMENSION.remove();
					PARALLEL_WORKER.set(Boolean.FALSE);
				}
			});
		}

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
		return submitIdleLevel(level, work).join();
	}

	public static boolean usesIdleWorker(ServerLevel level) {
		return isEnabled() && level.dimension() != Level.OVERWORLD
			&& !DimParallelConfig.mainThreadDimensions.contains(level.dimension().location());
	}

	public static <T> CompletableFuture<T> submitIdleLevel(ServerLevel level, Supplier<T> work) {
		if (!level.getServer().isSameThread()) {
			throw new IllegalStateException("Only the server can dispatch a new idle level task");
		}
		if (!usesIdleWorker(level)) {
			var previous = CURRENT_DIMENSION.get();
			CURRENT_DIMENSION.set(level);
			try {
				return CompletableFuture.completedFuture(work.get());
			} finally {
				if (previous == null) { CURRENT_DIMENSION.remove(); }
				else { CURRENT_DIMENSION.set(previous); }
			}
		}
		return CompletableFuture.supplyAsync(() -> {
			CURRENT_DIMENSION.set(level);
			PARALLEL_WORKER.set(true);
			IDLE_LEVEL_TASK.set(true);
			try {
				return work.get();
			} finally {
				IDLE_LEVEL_TASK.remove();
				WorkerChunkReads.finishTick();
				PARALLEL_WORKER.remove();
				CURRENT_DIMENSION.remove();
			}
		}, getPool());
	}

	private static ExecutorService getPool() {
		ExecutorService existing = POOL.get();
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
		ExecutorService created = Executors.newFixedThreadPool(desired, runnable -> {
			Thread thread = new Thread(runnable, "dim-parallel-worker");
			thread.setDaemon(true);
			return thread;
		});
		if (POOL.compareAndSet(null, created)) {
			LOGGER.info("[dimparallel_factory] Started worker pool with {} threads", desired);
			return created;
		}

		created.shutdown();
		return POOL.get();
	}

}



