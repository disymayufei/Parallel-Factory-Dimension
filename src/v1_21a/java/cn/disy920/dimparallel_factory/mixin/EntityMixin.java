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
import cn.disy920.dimparallel_factory.factory.travel.FactoryPortals;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.block.state.BlockState;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.EndPortalBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.21 及以上版本的传送门延迟处理。
 * <p>1.21 将 {@code handleNetherPortal} 和 {@code handleInsidePortal} 合并为 {@code handlePortal}，由每个实体的 {@code PortalProcessor} 驱动。
 * 传送最终调用 {@code Entity.changeDimension}，会修改<em>目标维度</em>的实体表和区块映射。原版仅在服务器主线程执行这些修改。
 * 维度工作线程将操作交给 {@link DimensionTickCoordinator#drainPortals()}，待所有工作线程完成本轮更新后再执行。
 * <p>末地传送有单独的处理。抵达时由 {@code EndPlatformFeature} 创建黑曜石平台，平台生成已通过 {@link EndPlatformFeatureMixin} 延迟执行。若再推迟抵达，玩家可能在平台生成前掉入虚空。
 * <p>{@code placePortalTicket} 只保持传送门框架下方的区块加载，可通过常规交接队列在目标维度所属线程执行。
 * @author MiaoTiao（上游作者）、Parallel Factory Dimension 贡献者
 * @reason 将跨维度传送交给服务器主线程，避免工作线程修改其他维度的数据
 */
@Mixin(Entity.class)
public abstract class EntityMixin {
    @Inject(method = "setAsInsidePortal", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$preventFactoryPortalCharge(Portal portal, BlockPos pos, CallbackInfo ci) {
        if (FactoryPortals.disabledIn(((Entity)(Object)this).level())) {
            ci.cancel();
        }
    }

    @WrapOperation(method = "checkInsideBlocks", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/state/BlockState;entityInside(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)V"))
    private void dimparallel_factory$guardPortalContact(BlockState state, Level level, BlockPos pos, Entity entity,
            Operation<Void> original) {
        if (!(level instanceof ServerLevel) || !FactoryPortals.isPortal(state)) {
            original.call(state, level, pos, entity);
        } else if (!FactoryPortals.disabledIn(level)) {
            FactoryPortals.runContact(() -> original.call(state, level, pos, entity));
        }
    }

	@Invoker("handlePortal")
	protected abstract void dimparallel_factory$callHandlePortal();

	@Inject(method = "placePortalTicket", at = @At("HEAD"), cancellable = true)
	private void dimparallel_factory$deferPlacePortalTicket(final BlockPos ticketPosition, final CallbackInfo ci) {
		if (((Entity) (Object) this).level() instanceof ServerLevel sl
			&& DimensionTickCoordinator.shouldDeferTo(sl)) {
			Entity self = (Entity) (Object) this;
			DimensionTickCoordinator.deferTo(sl, () -> self.placePortalTicket(ticketPosition));
			ci.cancel();
		}
	}

	@Inject(method = "handlePortal", at = @At("HEAD"), cancellable = true)
	private void dimparallel_factory$deferHandlePortal(final CallbackInfo ci) {
		Entity self = (Entity) (Object) this;
		if (DimensionTickCoordinator.isEnabled()
			&& DimensionTickCoordinator.isParallelThread()
			&& self.level() instanceof ServerLevel
			&& self.portalProcess != null
			&& (!(self.portalProcess instanceof PortalProcessorMixin portalProcessor
				&& portalProcessor.dimparallel_factory$getPortal() instanceof EndPortalBlock)
				|| self instanceof ServerPlayer && FactoryPortals.isEndExit(self.level(), self.portalProcess))) {
			DimensionTickCoordinator.deferToServerThread(() -> {
				if (!self.isRemoved()) {
					this.dimparallel_factory$callHandlePortal();
				}
			});
			ci.cancel();
		}
	}
}
