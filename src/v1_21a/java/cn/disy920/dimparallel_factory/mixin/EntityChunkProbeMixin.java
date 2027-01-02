package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Entity.class)
abstract class EntityChunkProbeMixin {
    // Connection ticks can run before a player's destination has a full chunk.
    // Retry next tick instead of starting a synchronous load just to sample eye fluid.
    @WrapOperation(method = "updateFluidOnEyes", require = 1, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;getFluidState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;"))
    private FluidState dimparallel_factory$eyeFluid(Level level, BlockPos pos, Operation<FluidState> original) {
        if ((Object) this instanceof ServerPlayer && level instanceof ServerLevel server
                && DimensionTickCoordinator.serverFeaturesEnabled()
                && server.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
            return Fluids.EMPTY.defaultFluidState();
        }
        return original.call(level, pos);
    }

    // This particular ray only resets fall distance. Keep movement, collision and
    // block interaction on their original paths, including for all living entities.
    @WrapOperation(method = "move", require = 1, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult dimparallel_factory$itemFallRay(Level level, ClipContext ray, Operation<BlockHitResult> original) {
        if ((Object) this instanceof ItemEntity && level instanceof ServerLevel server
                && DimensionTickCoordinator.serverFeaturesEnabled() && !dimparallel_factory$loadedRay(server, ray)) {
            var to = ray.getTo();
            var delta = ray.getFrom().subtract(to);
            return BlockHitResult.miss(to, Direction.getNearest(delta.x, delta.y, delta.z), BlockPos.containing(to));
        }
        return original.call(level, ray);
    }

    @Unique
    private static boolean dimparallel_factory$loadedRay(ServerLevel level, ClipContext ray) {
        var a = ray.getFrom();
        var b = ray.getTo();
        // Include the small endpoint extension used by BlockGetter.traverseBlocks.
        int x0 = Mth.floor(Math.min(a.x, b.x) - Math.abs(a.x - b.x) * 1.0E-7) >> 4;
        int x1 = Mth.floor(Math.max(a.x, b.x) + Math.abs(a.x - b.x) * 1.0E-7) >> 4;
        int z0 = Mth.floor(Math.min(a.z, b.z) - Math.abs(a.z - b.z) * 1.0E-7) >> 4;
        int z1 = Mth.floor(Math.max(a.z, b.z) + Math.abs(a.z - b.z) * 1.0E-7) >> 4;
        // Bound the work for extreme modded velocities.
        if (x1 - x0 > 8 || z1 - z0 > 8) {
            return false;
        }
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        return true;
    }
}
