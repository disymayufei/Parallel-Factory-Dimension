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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.minecraft.CrashReport;
import net.minecraft.ReportedException;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;
import org.jetbrains.annotations.Nullable;

public final class DimensionTickCoordinator {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static volatile boolean c2meThreadingGuardLoaded;
	private static volatile boolean serverFeaturesEnabled = false;

	private static final ThreadLocal<Boolean> PARALLEL_WORKER = ThreadLocal.withInitial(() -> Boolean.FALSE);
	private static final ThreadLocal<ServerLevel> CURRENT_DIMENSION = new ThreadLocal<>();
	private static final AtomicReference<ExecutorService> POOL = new AtomicReference<>();
	private static final ConcurrentHashMap<ServerLevel, ConcurrentLinkedQueue<Runnable>> HANDOFF_QUEUES = new ConcurrentHashMap<>();
	private static final ConcurrentLinkedQueue<Runnable> PORTAL_QUEUE = new ConcurrentLinkedQueue<>();

	private DimensionTickCoordinator() {
	}

	public static boolean isParallelThread() {
		return PARALLEL_WORKER.get();
	}

	public static @Nullable ServerLevel getCurrentDimension() {
		return CURRENT_DIMENSION.get();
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
		if (count == 0 || !isEnabled()) {
			for (int i = 0; i < count; i++) {
				ServerLevel level = levels.get(i);
				CURRENT_DIMENSION.set(level);
				long start = System.nanoTime();
				try {
					tickLevel(level, haveTime);
				} finally {
					elapsed[i] = System.nanoTime() - start;
					CURRENT_DIMENSION.remove();
				}
			}
			return new TickTimes(elapsed, queued);
		}

		ExecutorService pool = getPool();
		CountDownLatch latch = new CountDownLatch(count);
		AtomicReference<Throwable> failure = new AtomicReference<>();

		for (int i = 0; i < count; i++) {
			final int index = i;
			final ServerLevel level = levels.get(i);
			final long submitted = System.nanoTime();
			pool.execute(() -> {
				long start = System.nanoTime();
				queued[index] = Math.max(0, start - submitted);
				PARALLEL_WORKER.set(Boolean.TRUE);
				CURRENT_DIMENSION.set(level);
				try {
					tickLevel(level, haveTime);
				} catch (Throwable t) {
					CrashReport report = CrashReport.forThrowable(t, "Exception ticking world");
					level.fillReportDetails(report);
					failure.compareAndSet(null, new ReportedException(report));
				} finally {
					elapsed[index] = System.nanoTime() - start;
					CURRENT_DIMENSION.remove();
					PARALLEL_WORKER.set(Boolean.FALSE);
					latch.countDown();
				}
			});
		}

		await(latch);

		Throwable t = failure.get();
		if (t instanceof ReportedException re) {
			throw re;
		}
		if (t != null) {
			throw new ReportedException(CrashReport.forThrowable(t, "Exception ticking world in parallel"));
		}
		return new TickTimes(elapsed, queued);
	}

	public static void tickLevel(final ServerLevel level, final BooleanSupplier haveTime) {
		net.neoforged.neoforge.event.EventHooks.fireLevelTickPre(level, haveTime);
		level.tick(haveTime);
		net.neoforged.neoforge.event.EventHooks.fireLevelTickPost(level, haveTime);
	}

	public static LevelChunk emptyChunkFor(final Level level, final int x, final int z) {
		Holder<Biome> placeholder = level.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS);
		return new EmptyLevelChunk(level, new ChunkPos(x, z), placeholder);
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

	private static void await(final CountDownLatch latch) {
		boolean interrupted = false;
		// 等待期间即使收到中断也要等到工作线程结束。若主线程提前开始保存或关闭世界，工作线程可能还在修改同一维度。
		while (latch.getCount() > 0) {
			try {
				latch.await();
			} catch (InterruptedException e) {
				interrupted = true;
			}
		}
		if (interrupted) {
			Thread.currentThread().interrupt();
		}
	}
}



