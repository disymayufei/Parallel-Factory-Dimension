package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.LoadedChunkAccess;
import cn.disy920.dimparallel_factory.core.SableStepChanges;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.neoforge.physics.callback.BeltBlockCallback", remap = false)
abstract class SableBeltCollisionMixin {
    @WrapOperation(method = "sable$onCollision", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"))
    private BlockEntity dimparallel_factory$readBelt(ServerLevel level, BlockPos pos, Operation<BlockEntity> original) {
        if (!SableStepChanges.isStepping(level)) {
            return original.call(level, pos);
        }
        var chunk = ((LoadedChunkAccess)level.getChunkSource()).dimparallel_factory$loadedChunk(pos.getX() >> 4, pos.getZ() >> 4);
        // Creating a missing block entity can fire mod hooks while the native step is waiting.
        var entity = chunk == null ? null : chunk.getBlockEntities().get(pos);
        return entity == null || entity.isRemoved() ? null : entity;
    }
}
