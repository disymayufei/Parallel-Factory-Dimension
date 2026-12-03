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

import java.util.List;
import java.util.Set;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.jetbrains.annotations.Nullable;

/**
 * Mixin 配置插件，为后续按条件启用 Mixin 提供入口。
 * <p>目前 {@code dimparallel_factory.mixins.json} 中的所有 Mixin 均会启用。仅含核心功能的构建不内置 Lithium，无需跳过其对 {@code ServerChunkCache.getChunk} 的冲突 {@code @Overwrite}，因此 {@link #shouldApplyMixin} 始终返回 true。
 */
public final class DimParallelMixinPlugin implements IMixinConfigPlugin {
	@Override
	public void onLoad(final String mixinPackage) {
	}

	@Override
	public @Nullable String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(final String targetClassName, final String mixinClassName) {
		return true;
	}

	@Override
	public void acceptTargets(final Set<String> myTargets, final Set<String> otherTargets) {
	}

	@Override
	public @Nullable List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(
		final String targetClassName,
		final org.objectweb.asm.tree.ClassNode targetClass,
		final String mixinClassName,
		final IMixinInfo mixinInfo
	) {
	}

	@Override
	public void postApply(
		final String targetClassName,
		final org.objectweb.asm.tree.ClassNode targetClass,
		final String mixinClassName,
		final IMixinInfo mixinInfo
	) {
	}
}