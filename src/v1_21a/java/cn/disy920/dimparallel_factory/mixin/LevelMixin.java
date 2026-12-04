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
import cn.disy920.dimparallel_factory.core.WorkerChunkReads;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import cn.disy920.dimparallel_factory.factory.travel.FactoryPortals;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 原版 {@code Level.getBlockEntity} 用 {@code Thread.currentThread() != this.thread} 检查调用线程，其中 {@code thread} 是构造时记录的服务器主线程。
 * 因此，维度工作线程查询投掷器、漏斗、比较器等方块实体时原本都会得到 {@code null}。
 * 维度在本轮更新中仅由所属工作线程执行。此 Mixin 让该线程跳过上述检查，沿正常的区块查询路径取得方块实体；{@link ServerChunkCacheMixin} 已为所属线程提供真实区块。
 */
@Mixin(Level.class)
public abstract class LevelMixin {
    @WrapOperation(method = "getBlockState", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;getChunk(II)Lnet/minecraft/world/level/chunk/LevelChunk;"))
    private LevelChunk dimparallel_factory$readBlockChunk(Level level, int x, int z, Operation<LevelChunk> original) {
        if (!DimensionTickCoordinator.isParallelThread()) {
            return original.call(level, x, z);
        }
        return WorkerChunkReads.read(level, x, z, () -> original.call(level, x, z));
    }

    @WrapOperation(method = "getFluidState", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;getChunkAt(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/chunk/LevelChunk;"))
    private LevelChunk dimparallel_factory$readFluidChunk(Level level, BlockPos pos, Operation<LevelChunk> original) {
        if (!DimensionTickCoordinator.isParallelThread()) {
            return original.call(level, pos);
        }
        return WorkerChunkReads.read(level, pos.getX() >> 4, pos.getZ() >> 4, () -> original.call(level, pos));
    }

    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
        at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$preventFactoryPortalBlock(BlockPos pos, net.minecraft.world.level.block.state.BlockState state,
            int flags, int recursion, CallbackInfoReturnable<Boolean> ci) {
        if (FactoryPortals.isPortal(state)
                && FactoryPortals.disabledIn((Level)(Object)this)) {
            ci.setReturnValue(false);
        }
    }

	@Inject(method = "getBlockEntity", at = @At("HEAD"), cancellable = true)
	private void dimparallel_factory$resolveBlockEntityOnWorker(final BlockPos pos, final CallbackInfoReturnable<BlockEntity> cir) {
		if (!DimensionTickCoordinator.isParallelThread()
			|| !DimensionTickCoordinator.isEnabled()) {
			return;
		}

		Level self = (Level) (Object) this;
		if (DimensionTickCoordinator.getCurrentDimension() != self) {
			if (DimensionTickCoordinator.hasLogisticsAccess(self) && self.isInWorldBounds(pos)) {
				var chunk = self.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
				cir.setReturnValue(chunk == null ? null : chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK));
			}
			return;
		}
		if (!self.isInWorldBounds(pos)) {
			cir.setReturnValue(null);
			return;
		}
		cir.setReturnValue(self.getChunkAt(pos).getBlockEntity(pos, LevelChunk.EntityCreationType.IMMEDIATE));
	}
}
