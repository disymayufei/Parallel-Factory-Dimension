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

package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import cn.disy920.dimparallel_factory.core.LoadedChunkAccess;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.jetbrains.annotations.Nullable;

/**
 * 在 {@code ServerChunkCache.getChunk} 中为维度工作线程提供真实区块。
 * <p>在 1.21 至 1.21.4 中，各加载阶段对应的区块异步结果从 {@code ChunkHolder} 移到了 {@code GenerationChunkHolder}（所有可见区块持有者的父类）。
 * 区块票仍使用四参数的 {@code addRegionTicket}；{@code ChunkPos} 仍通过 {@code asLong}/{@code toLong} 打包坐标。
 * @author MiaoTiao（上游作者）、Parallel Factory Dimension 贡献者
 * @reason 允许维度工作线程读取区块，避免因等待服务器主线程的任务队列而死锁
 */
@Mixin(ServerChunkCache.class)
public abstract class ServerChunkCacheMixin implements LoadedChunkAccess {
	@Shadow
	@Final
	protected abstract @Nullable ChunkHolder getVisibleChunkIfPresent(long key);

	@Shadow
	public abstract Level getLevel();

	@Shadow
	public abstract boolean pollTask();

	@Shadow
	public abstract <T> void addRegionTicket(TicketType<T> type, ChunkPos pos, int distance, T key);

	@Shadow
	abstract boolean runDistanceManagerUpdates();

	@Shadow
	@Final
	public ChunkMap chunkMap;

	@Unique
	private void dimparallel_factory$acquireWorld() {
		if (this.getLevel() instanceof ServerLevel level) {
			IndependentFactories.acquire(level);
		}
	}

	@Inject(method = {"addRegionTicket", "removeRegionTicket", "updateChunkForced", "save", "close"}, at = @At("HEAD"))
	private void dimparallel_factory$ticketOrStorageWrite(CallbackInfo ci) {
		dimparallel_factory$acquireWorld();
	}

	@Inject(method = {"hasChunk", "getChunkFuture"}, at = @At("HEAD"))
	private void dimparallel_factory$inspectChunk(CallbackInfoReturnable<?> ci) {
		dimparallel_factory$acquireWorld();
	}

	@Inject(
		method = "getChunk(IILnet/minecraft/world/level/chunk/status/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/ChunkAccess;",
		at = @At("HEAD"),
		cancellable = true
	)
	private void dimparallel_factory$resolveChunkOnWorker(
		final int x,
		final int z,
		final ChunkStatus status,
		final boolean create,
		final CallbackInfoReturnable<ChunkAccess> cir
	) {
		dimparallel_factory$acquireWorld();
		if (!DimensionTickCoordinator.isParallelThread() || !DimensionTickCoordinator.isEnabled()) {
			return;
		}

		ServerLevel self = (ServerLevel) this.getLevel();
		boolean remote = DimensionTickCoordinator.getCurrentDimension() != self;
		if (remote && !DimensionTickCoordinator.hasLogisticsAccess(self)) {
			cir.setReturnValue(create ? DimensionTickCoordinator.emptyChunkFor(self, x, z) : null);
			return;
		}

		ChunkHolder holder = this.getVisibleChunkIfPresent(ChunkPos.asLong(x, z));
		ChunkAccess chunk = holder == null ? null : holder.getChunkIfPresent(status);
		if (chunk == null && holder != null && status == ChunkStatus.FULL
				&& holder.getClass().getName().equals("dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder")) {
			chunk = holder.getTickingChunk();
		}
		if (chunk != null) {
			cir.setReturnValue(chunk);
			return;
		}
		if (remote) {
			cir.setReturnValue(create ? DimensionTickCoordinator.emptyChunkFor(self, x, z) : null);
			return;
		}

		if (!create && (holder == null || holder.getTicketLevel() > ChunkLevel.byStatus(status))) {
			cir.setReturnValue(null);
			return;
		}

		ChunkAccess generated = this.dimparallel_factory$waitForChunk(x, z, status, create);
		cir.setReturnValue(generated != null ? generated : DimensionTickCoordinator.emptyChunkFor(self, x, z));
	}

	@Inject(
		method = "getChunkNow(II)Lnet/minecraft/world/level/chunk/LevelChunk;",
		at = @At("HEAD"),
		cancellable = true
	)
	private void dimparallel_factory$resolveChunkNowOnWorker(
		final int x, final int z, final CallbackInfoReturnable<LevelChunk> cir
	) {
		dimparallel_factory$acquireWorld();
		if (!DimensionTickCoordinator.isParallelThread() || !DimensionTickCoordinator.isEnabled()) {
			return;
		}

		ServerLevel self = (ServerLevel) this.getLevel();
		if (DimensionTickCoordinator.getCurrentDimension() != self && !DimensionTickCoordinator.hasLogisticsAccess(self)) {
			cir.setReturnValue(null);
			return;
		}

		cir.setReturnValue(dimparallel_factory$loadedChunk(x, z));
	}

	@Override
	public @Nullable LevelChunk dimparallel_factory$loadedChunk(int x, int z) {
		ChunkHolder holder = this.getVisibleChunkIfPresent(ChunkPos.asLong(x, z));
		if (holder == null) {
			return null;
		}

		ChunkAccess chunk = holder.getChunkIfPresent(ChunkStatus.FULL);
		if (chunk == null && holder.getClass().getName().equals("dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder")) {
			chunk = holder.getTickingChunk();
		}
		return chunk instanceof LevelChunk levelChunk ? levelChunk : null;
	}

	@Unique
	private @Nullable ChunkAccess dimparallel_factory$waitForChunk(
		final int x, final int z, final ChunkStatus targetStatus, final boolean loadOrGenerate
	) {
		ChunkPos pos = new ChunkPos(x, z);
		int targetTicketLevel = ChunkLevel.byStatus(targetStatus);

		ChunkHolder resolved;
		if (loadOrGenerate) {
			this.addRegionTicket(TicketType.UNKNOWN, pos, 0, pos);
			this.runDistanceManagerUpdates();
			resolved = this.getVisibleChunkIfPresent(pos.toLong());
		} else {
			resolved = this.getVisibleChunkIfPresent(pos.toLong());
			if (resolved != null && resolved.getTicketLevel() > targetTicketLevel) {
				return null;
			}
		}

		if (resolved == null) {
			return null;
		}

		CompletableFuture<ChunkResult<ChunkAccess>> future;
		try {
			future = resolved.scheduleChunkGenerationTask(targetStatus, this.chunkMap);
		} catch (Throwable t) {
			return null;
		}

		if (future.isDone()) {
			try {
				return future.join().orElse(null);
			} catch (CompletionException e) {
				return null;
			}
		}

		while (!future.isDone()) {
			if (!this.pollTask()) {
				LockSupport.parkNanos(100_000L);
			}
		}

		try {
			return future.join().orElse(null);
		} catch (CompletionException e) {
			return null;
		}
	}
}
