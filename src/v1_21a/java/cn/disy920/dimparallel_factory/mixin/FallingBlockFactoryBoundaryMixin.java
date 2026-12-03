/*
 * Parallel Factory Dimension
 * 下落方块的边界规则沿用 Enclosure 的权限语义。
 * 上游项目：Enclosure 0.4.8.1, https://github.com/disymayufei/Enclosure/tree/1541dac
 * 上游版权声明：Copyright (c) 2022-2024, zly2006 & contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 * This port is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free
 * Software Foundation, version 3 only.
 *
 * This port is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for
 * more details.
 *
 * You should have received a copy of the GNU General Public License along
 * with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.FactoryBoundary;
import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 下落方块进入工厂区域时，参照 Enclosure 的边界权限进行检查。 */
@Mixin(FallingBlockEntity.class)
public abstract class FallingBlockFactoryBoundaryMixin {
    @Unique private static final String DIMPARALLEL_ORIGIN = "dimparallel_falling_origin";

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void dimparallel_factory$saveOrigin(CompoundTag tag, CallbackInfo ci) {
        var entity = (FallingBlockEntity) (Object) this;
        if (cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled() && entity.level() instanceof ServerLevel level
                && level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator) {
            tag.put(DIMPARALLEL_ORIGIN, NbtUtils.writeBlockPos(entity.getStartPos()));
        }
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void dimparallel_factory$restoreOrigin(CompoundTag tag, CallbackInfo ci) {
        var entity = (FallingBlockEntity) (Object) this;
        if (cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled() && entity.level() instanceof ServerLevel level
                && level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator) {
            entity.setStartPos(NbtUtils.readBlockPos(tag, DIMPARALLEL_ORIGIN).orElse(entity.blockPosition()));
        }
    }

    @Inject(method = "tick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
        cancellable = true)
    private void dimparallel_factory$protectLanding(CallbackInfo ci, @Local(ordinal = 0) BlockPos landing) {
        var entity = (FallingBlockEntity) (Object) this;
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }
        BlockPos origin = entity.getStartPos();
        if (!FactoryBoundary.incoming(origin.getX(), origin.getZ(), landing.getX(), landing.getZ())
                || FactoryProtection.permitsEnvironment(level, "falling_block")) {
            return;
        }
        var block = entity.getBlockState().getBlock();
        entity.discard();
        if (entity.dropItem && level.getGameRules().getBoolean(GameRules.RULE_DOENTITYDROPS)) {
            entity.callOnBrokenAfterFall(block, landing);
            entity.spawnAtLocation(block);
        }
        ci.cancel();
    }
}
