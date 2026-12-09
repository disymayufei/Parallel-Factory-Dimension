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
        if (mixinClassName.endsWith(".FactoryControllerTickMixin") || mixinClassName.endsWith(".FactoryControllerGaugeMixin")
                || mixinClassName.endsWith(".FactoryControllerDemandMixin")) {
            return LoadingModList.get().getModFileById("createfactorycontroller") != null;
        }
		if (mixinClassName.equals("cn.disy920.dimparallel_factory.mixin.SableAnimationRandomMixin")) {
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
		int required = Opcodes.ACC_STATIC | Opcodes.ACC_NATIVE;
		for (var method : targetClass.methods) {
			if (method.name.equals("step") && method.desc.equals("(JD)V") && (method.access & required) == required) {
				// JNI 方法没有 Java 方法体。由 JVM 在调用原生实现前获取 Rapier3D 的类锁。
				method.access |= Opcodes.ACC_SYNCHRONIZED;
				return;
			}
		}
		org.slf4j.LoggerFactory.getLogger("dimparallel_factory").warn(
			"Sable Rapier3D has no static native step(long, double); the Rapier step lock was not applied.");
	}
}
