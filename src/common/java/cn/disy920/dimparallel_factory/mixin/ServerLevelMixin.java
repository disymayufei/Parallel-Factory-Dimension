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
import cn.disy920.dimparallel_factory.factory.performance.FactoryExplosionWork;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProgressListener;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
	@WrapMethod(method = "save")
	private void dimparallel_factory$saveOnOwner(ProgressListener listener, boolean flush, boolean skip, Operation<Void> original) {
		var level = (ServerLevel)(Object)this;
		try (var scope = IndependentFactories.saving(level.getServer())) {
			IndependentFactories.acquire(level);
			original.call(listener, flush, skip);
		}
	}

	@WrapMethod(method = "close")
	private void dimparallel_factory$closeOnOwner(Operation<Void> original) {
		var level = (ServerLevel)(Object)this;
		try (var scope = IndependentFactories.saving(level.getServer())) {
			IndependentFactories.acquire(level);
			original.call();
		}
	}

	@Inject(method = {"addNewPlayer", "addRespawnedPlayer", "addDuringTeleport", "removePlayerImmediately"}, at = @At("HEAD"))
	private void dimparallel_factory$acquireForWorldChange(CallbackInfo ci) {
		IndependentFactories.acquire((ServerLevel)(Object)this);
	}

	// Entity selectors and scheduled ticks can bypass getChunk and getEntity entirely.
	// Acquire only the actual world being queried, before exposing its mutable getter.
	@Inject(method = {"addFreshEntity", "addWithUUID", "getEntity", "setChunkForced",
		"getEntities()Lnet/minecraft/world/level/entity/LevelEntityGetter;",
		"getBlockTicks()Lnet/minecraft/world/ticks/LevelTicks;",
		"getFluidTicks()Lnet/minecraft/world/ticks/LevelTicks;"}, at = @At("HEAD"))
	private void dimparallel_factory$acquireForEntityOrTicket(CallbackInfoReturnable<?> ci) {
		IndependentFactories.acquire((ServerLevel)(Object)this);
	}

	// ServerLevel 同时用该参数计算服务端爆炸并构造客户端数据包。
	@ModifyVariable(method = "explode", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private float dimparallel_factory$limitFactoryBlastRadius(float radius) {
		return FactoryExplosionWork.applies((ServerLevel)(Object)this) ? FactoryExplosionWork.radius(radius) : radius;
	}

	@Inject(method = "tick", at = @At("HEAD"))
	private void dimparallel_factory$drainHandoffQueue(BooleanSupplier haveTime, CallbackInfo ci) {
		if (DimensionTickCoordinator.isEnabled()) {
			DimensionTickCoordinator.drain((ServerLevel) (Object) this);
		}
	}

	@Inject(method = "addDuringTeleport", at = @At("HEAD"), cancellable = true)
	private void dimparallel_factory$deferTeleportAdd(Entity entity, CallbackInfo ci) {
		ServerLevel self = (ServerLevel) (Object) this;
		if (DimensionTickCoordinator.shouldDeferTo(self)) {
			DimensionTickCoordinator.deferTo(self, () -> self.addDuringTeleport(entity));
			ci.cancel();
		}
	}

	@Inject(method = "addFreshEntity", at = @At("HEAD"), cancellable = true)
	private void dimparallel_factory$deferFreshAdd(Entity entity, CallbackInfoReturnable<Boolean> ci) {
		ServerLevel self = (ServerLevel) (Object) this;
		if (DimensionTickCoordinator.shouldDeferTo(self)) {
			DimensionTickCoordinator.deferTo(self, () -> self.addFreshEntity(entity));
			// 这里必须返回 FALSE。实体尚未加入本维度，要等目标维度下一刻开始时，延迟操作才会将其加入。
			// 若提前返回 TRUE，根据返回值继续操作的调用方会访问一个尚不存在的实体。
			ci.setReturnValue(Boolean.FALSE);
		}
	}

	@Inject(method = "resetEmptyTime", at = @At("HEAD"), cancellable = true)
	private void dimparallel_factory$deferResetEmptyTime(CallbackInfo ci) {
		ServerLevel self = (ServerLevel) (Object) this;
		if (DimensionTickCoordinator.shouldDeferTo(self)) {
			DimensionTickCoordinator.deferTo(self, self::resetEmptyTime);
			ci.cancel();
		}
	}
}
