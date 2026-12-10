package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.LoadedChunkAccess;
import cn.disy920.dimparallel_factory.core.SableStepChanges;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.api.physics.callback.BlockSubLevelCollisionCallback.CollisionResult;
import dev.ryanhcode.sable.physics.callback.BeehiveBlockCallback;
import dev.ryanhcode.sable.physics.callback.BellBlockCallback;
import dev.ryanhcode.sable.physics.callback.ExplosiveBlockCallback;
import dev.ryanhcode.sable.physics.callback.FragileBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.physics.callback.FragileBlockCallback", remap = false)
abstract class SableCollisionCallbackMixin {
    @WrapOperation(method = "sable$onCollision", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState dimparallel_factory$readCollisionState(ServerLevel level, BlockPos pos, Operation<BlockState> original) {
        if (!SableStepChanges.isStepping(level)) { return original.call(level, pos); }
        var chunk = ((LoadedChunkAccess)level.getChunkSource()).dimparallel_factory$loadedChunk(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(pos);
    }

    @WrapOperation(method = "sable$onCollision", at = @At(value = "INVOKE",
        target = "Ldev/ryanhcode/sable/physics/callback/FragileBlockCallback;onHit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lorg/joml/Vector3d;)Ldev/ryanhcode/sable/api/physics/callback/BlockSubLevelCollisionCallback$CollisionResult;"))
    private CollisionResult dimparallel_factory$dispatchHit(FragileBlockCallback callback, ServerLevel level, BlockPos pos,
            BlockState hitState, Vector3d velocity, Operation<CollisionResult> original) {
        var type = callback.getClass();
        boolean removesContact = type == FragileBlockCallback.class || type == ExplosiveBlockCallback.class;
        boolean ringsCreateBell = type.getName().equals("dev.ryanhcode.sable.neoforge.physics.callback.AbstractBellBlockCallback");
        if (SableStepChanges.isStepping(level) && (removesContact || ringsCreateBell || type == BellBlockCallback.class || type == BeehiveBlockCallback.class)) {
            var hitPos = pos.immutable();
            var hitVelocity = new Vector3d(velocity);
            if (SableStepChanges.enqueueWorldEffect(level, () -> {
                var chunk = ((LoadedChunkAccess)level.getChunkSource()).dimparallel_factory$loadedChunk(hitPos.getX() >> 4, hitPos.getZ() >> 4);
                if (chunk != null && chunk.getBlockState(hitPos) == hitState) {
                    original.call(callback, level, hitPos, hitState, hitVelocity);
                }
            })) {
                return removesContact ? new CollisionResult(CollisionResult.NONE.tangentMotion(), true) : CollisionResult.NONE;
            }
        }
        return original.call(callback, level, pos, hitState, velocity);
    }
}
