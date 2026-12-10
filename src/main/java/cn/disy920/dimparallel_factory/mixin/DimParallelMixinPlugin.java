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
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.jetbrains.annotations.Nullable;

/** 按运行环境应用 Sable 的客户端动画和 Rapier 物理兼容补丁。 */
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
        if (mixinClassName.endsWith(".SableBeltCollisionMixin")) {
            return LoadingModList.get().getModFileById("sable") != null && LoadingModList.get().getModFileById("create") != null;
        }
        if (mixinClassName.endsWith(".FactoryControllerTickMixin") || mixinClassName.endsWith(".FactoryControllerGaugeMixin")
                || mixinClassName.endsWith(".FactoryControllerDemandMixin")) {
            return LoadingModList.get().getModFileById("createfactorycontroller") != null;
        }
		if (mixinClassName.equals("cn.disy920.dimparallel_factory.mixin.SableAnimationRandomMixin")
			|| mixinClassName.endsWith(".SableCollisionCallbackMixin")) {
			return LoadingModList.get().getModFileById("sable") != null;
		}
        if (mixinClassName.endsWith(".CreateGaugeOrdersMixin") || mixinClassName.endsWith(".CreateRedstoneOrderMixin") || mixinClassName.endsWith(".CreateOrderPacketMixin") || mixinClassName.endsWith(".CreateTickerOrdersMixin")
                || mixinClassName.endsWith(".CreateTickerAddressAccessor") || mixinClassName.endsWith(".CreateInventoryIdentityMixin")
                || mixinClassName.endsWith(".CreatePackagerInventoryMixin")) {
            return LoadingModList.get().getModFileById("create") != null;
        }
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
		if (!mixinClassName.equals("cn.disy920.dimparallel_factory.mixin.SableRapierStepMixin")
			|| !targetClassName.equals("dev.ryanhcode.sable.physics.impl.rapier.Rapier3D")) {
			return;
		}
		// All scenes use this JNI bridge, including scene-less collider registry calls.
		// JVM method monitors are released on both normal and exceptional native returns.
		int required = Opcodes.ACC_STATIC | Opcodes.ACC_NATIVE;
		for (var method : targetClass.methods) {
			if ((method.access & required) == required) {
				method.access |= Opcodes.ACC_SYNCHRONIZED;
			}
		}
	}
}
