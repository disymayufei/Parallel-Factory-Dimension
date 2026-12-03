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

import java.util.Optional;
import net.minecraft.BlockUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.portal.PortalForcer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A 系列（1.20.6）的传送门延迟创建逻辑。
 * <p>1.20.6 的 {@code BlockUtil} 位于 {@code net.minecraft} 根包，后续版本将其移至 {@code net.minecraft.util}。{@code FoundRectangle} 是 {@code BlockUtil} 的内部类。
 */
@Mixin(PortalForcer.class)
public abstract class PortalForcerMixin {
	@Shadow
	@Final
	private ServerLevel level;

	@Inject(method = "createPortal", at = @At("HEAD"), cancellable = true)
	private void dimparallel_factory$deferCreatePortal(
		final BlockPos origin,
		final Direction.Axis portalAxis,
		final CallbackInfoReturnable<Optional<BlockUtil.FoundRectangle>> cir
	) {
		if (FactoryPortals.disabledIn(level)) {
			cir.setReturnValue(Optional.empty());
		} else if (DimensionTickCoordinator.shouldDeferToServerThread()) {
			PortalForcer self = (PortalForcer) (Object) this;
			DimensionTickCoordinator.deferToServerThread(() -> self.createPortal(origin, portalAxis));
			cir.setReturnValue(Optional.empty());
		}
	}
}
