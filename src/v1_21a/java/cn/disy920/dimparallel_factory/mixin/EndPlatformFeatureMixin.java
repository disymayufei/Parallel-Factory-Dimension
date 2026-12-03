/*
 * Parallel Factory Dimension
 * 上游项目：minecraft-multicore-mod v1.7.0
 * https://github.com/miaotiao-lin/minecraft-multicore-mod/tree/v1.7.0
 * Copyright (c) 2026 MiaoTiao
 *
 * SPDX-License-Identifier: MIT
 * 本上游文件使用 MIT 许可证。
 * 原始授权及免责声明见 META-INF/MIT-LICENSE.txt。
 */

package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.feature.EndPlatformFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EndPlatformFeature.class)
public abstract class EndPlatformFeatureMixin {
	@Inject(method = "createEndPlatform", at = @At("HEAD"), cancellable = true)
	private static void dimparallel_factory$deferCreateEndPlatform(
		final ServerLevelAccessor newLevel,
		final BlockPos origin,
		final boolean dropResources,
		final CallbackInfo ci
	) {
		if (newLevel instanceof ServerLevel sl && DimensionTickCoordinator.shouldDeferTo(sl)) {
			DimensionTickCoordinator.deferTo(sl, () -> EndPlatformFeature.createEndPlatform(newLevel, origin, dropResources));
			ci.cancel();
		}
	}
}
