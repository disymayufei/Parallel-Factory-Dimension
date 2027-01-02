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

import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import cn.disy920.dimparallel_factory.core.DimensionSelection;
import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.core.FactoryPlayers;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerChunkCache;
import cn.disy920.dimparallel_factory.factory.performance.FactoryTickMonitor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import net.minecraft.CrashReport;
import net.minecraft.ReportedException;
import net.minecraft.gametest.framework.GameTestTicker;
import net.neoforged.neoforge.gametest.GameTestHooks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerFunctionManager;
import net.minecraft.server.ServerTickRateManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerConnectionListener;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.Level;
import net.minecraft.resources.ResourceKey;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A 系列（1.20.6）的 MinecraftServer 补丁。
 * <p>1.20.6 没有 {@code ServerClockManager}、{@code ServerDebugSubscribers} 或 {@code ServerActivityMonitor}。
 * 该版本的 {@code tickChildren} 使用 {@code public}，后续版本使用 {@code protected}。这里沿用 1.20.6 的执行顺序：函数、维度、连接、玩家、逐刻任务，最后发送区块。
 * @author MiaoTiao（上游作者）、Parallel Factory Dimension 贡献者
 * @reason 让多个 CPU 核心同时更新不同维度，保留每个维度原有的更新逻辑
 */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {
	@Shadow
	private int tickCount;

	@Shadow(remap = false) private Map<ResourceKey<Level>, long[]> perWorldTickTimes;

	@Unique
	private void dimparallel_factory$recordWorldTime(ServerLevel level, long elapsed) {
		this.perWorldTickTimes.computeIfAbsent(level.dimension(), ignored -> new long[100])[this.tickCount % 100] = elapsed;
	}

	@Shadow
	private List<Runnable> tickables;

	@Shadow
	public PlayerList getPlayerList() {
		throw new AssertionError();
	}

	@Shadow
	public ServerFunctionManager getFunctions() {
		throw new AssertionError();
	}

	@Shadow
	public ServerTickRateManager tickRateManager() {
		throw new AssertionError();
	}

	@Shadow
	public Iterable<ServerLevel> getAllLevels() {
		throw new AssertionError();
	}

	@Shadow
	public ProfilerFiller getProfiler() {
		throw new AssertionError();
	}

	@Shadow
	private void synchronizeTime(ServerLevel level) {
		throw new AssertionError();
	}

	@Shadow
	@Final
	private ServerConnectionListener connection;

	@WrapMethod(method = "reloadResources")
	private CompletableFuture<Void> dimparallel_factory$reloadResources(Collection<String> packs,
			Operation<CompletableFuture<Void>> reload) {
		return IndependentFactories.reloadResources((MinecraftServer)(Object)this, packs, () -> reload.call(packs));
	}

	@Inject(method = "tickServer", at = @At("HEAD"))
	private void dimparallel_factory$collectWorlds(BooleanSupplier haveTime, CallbackInfo ci) {
		IndependentFactories.begin((MinecraftServer)(Object)this);
	}

	@Inject(method = "tickServer", at = @At("RETURN"))
	private void dimparallel_factory$dispatchWorlds(BooleanSupplier haveTime, CallbackInfo ci) {
		IndependentFactories.dispatch((MinecraftServer)(Object)this, this::dimparallel_factory$recordWorldTime);
	}

	@ModifyArg(method = "waitUntilNextTick", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/server/MinecraftServer;managedBlock(Ljava/util/function/BooleanSupplier;)V"), index = 0)
	private BooleanSupplier dimparallel_factory$resumeOverdueWorlds(BooleanSupplier finished) {
		return IndependentFactories.idleCheck((MinecraftServer)(Object)this, finished);
	}

	// pollTaskInternal also runs between ticks and during managedBlock. Only the world owner may pump this queue.
	@WrapOperation(method = "pollTaskInternal", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/server/level/ServerChunkCache;pollTask()Z"))
	private boolean dimparallel_factory$pollIdleWorld(ServerChunkCache chunks, Operation<Boolean> poll) {
		if (chunks.getLevel() instanceof ServerLevel level && !IndependentFactories.mayPoll(level)) {
			return false;
		}
		return poll.call(chunks);
	}

	@Inject(method = "getMaxChainedNeighborUpdates", at = @At("HEAD"), cancellable = true)
	private void dimparallel_factory$overrideChainLimit(final CallbackInfoReturnable<Integer> cir) {
		if (DimensionTickCoordinator.isEnabled()) {
			cir.setReturnValue(DimParallelConfig.maxChainedNeighborUpdates);
		}
	}

	/**
	 * 并行调度维度更新。主世界始终按原版时序在服务器主线程单独完成本刻更新，然后由专用工作线程并行更新其他维度。
	 */
	@Inject(method = "tickChildren", at = @At("HEAD"), cancellable = true)
	private void dimparallel_factory$tickChildren(final BooleanSupplier haveTime, CallbackInfo ci) {
		if (!DimensionTickCoordinator.isEnabled()) {
			return;
		}
		ci.cancel();
		ProfilerFiller profiler = this.getProfiler();
		this.getPlayerList().getPlayers().forEach(player -> player.connection.suspendFlushing());
		profiler.push("commandFunctions");
		this.getFunctions().tick();
		profiler.pop();

		profiler.push("levels");
		List<ServerLevel> levels = new ArrayList<>();
		for (ServerLevel level : this.getAllLevels()) {
			levels.add(level);
		}

		if (levels.size() > 1 && DimensionTickCoordinator.isEnabled()) {
			ServerLevel overworld = null;
			
			for (ServerLevel level : levels) {
				if (level.dimension() == Level.OVERWORLD) {
					overworld = level;
				}
			}

			List<ServerLevel> otherDimensions = IndependentFactories.select((MinecraftServer)(Object)this,
				DimensionSelection.secondary(levels, overworld));

			if (overworld != null) {
				final ServerLevel mainThreadLevel = overworld;
				profiler.push(() -> mainThreadLevel + " " + mainThreadLevel.dimension().location());
				profiler.push("tick");
				long started = System.nanoTime();
				try {
					DimensionTickCoordinator.tickLevel(overworld, haveTime);
				} catch (Throwable t) {
					CrashReport report = CrashReport.forThrowable(t, "Exception ticking world");
					overworld.fillReportDetails(report);
					throw new ReportedException(report);
				}
				dimparallel_factory$recordWorldTime(overworld, System.nanoTime() - started);
				profiler.pop();
				profiler.pop();
			}

			if (!otherDimensions.isEmpty()) {
				var times = DimensionTickCoordinator.tickLevelsTimed(otherDimensions, haveTime);
				for (int i = 0; i < otherDimensions.size(); i++) {
					var level = otherDimensions.get(i);
					dimparallel_factory$recordWorldTime(level, times.executionNanos()[i]);
					FactoryTickMonitor.recordQueue(level, times.queueNanos()[i]);
				}
			}

			IndependentFactories.beforePortals((MinecraftServer)(Object)this);
			DimensionTickCoordinator.drainPortals();
		} else {
			for (ServerLevel level : levels) {
				profiler.push(() -> level + " " + level.dimension().location());
				profiler.push("tick");
				long started = System.nanoTime();
				try {
					DimensionTickCoordinator.tickLevel(level, haveTime);
				} catch (Throwable t) {
					CrashReport report = CrashReport.forThrowable(t, "Exception ticking world");
					level.fillReportDetails(report);
					throw new ReportedException(report);
				}
				dimparallel_factory$recordWorldTime(level, System.nanoTime() - started);
				profiler.pop();
				profiler.pop();
			}
		}

		// 原版每 20 刻在维度循环中广播一次维度时间。替换该循环后仍需显式同步，否则客户端只会从登录或重生时收到的时间自行推算，逐渐产生偏差。
		// 正在后台更新的有人工厂在交还维度时再发送时间包。
		if (this.tickCount % 20 == 0) {
			profiler.push("timeSync");
			for (ServerLevel level : levels) {
				if (!IndependentFactories.busy(level)) {
					this.synchronizeTime(level);
				} else if (FactoryPlayers.enabled()) {
					FactoryPlayers.deferTime(level, () -> this.synchronizeTime(level));
				}
			}
			profiler.pop();
		}

		profiler.popPush("connection");
		this.connection.tick();
		profiler.popPush("players");
		this.getPlayerList().tick();
		profiler.popPush("gameTests");
		if (GameTestHooks.isGametestEnabled() && this.tickRateManager().runsNormally()) {
			GameTestTicker.SINGLETON.tick();
		}

		profiler.popPush("server gui refresh");
		for (Runnable tickable : this.tickables) {
			tickable.run();
		}

		profiler.popPush("send chunks");
		for (ServerPlayer player : this.getPlayerList().getPlayers()) {
			if (!FactoryPlayers.handlesConnection(player.connection)) {
				player.connection.chunkSender.sendNextChunks(player);
			}
			player.connection.resumeFlushing();
		}

		profiler.pop();
	}
}




