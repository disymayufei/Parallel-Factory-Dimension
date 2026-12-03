package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.FactoryBoundary;
import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 若活塞将影响边界两侧，在它移动或破坏任何方块前取消本次动作。 */
@Mixin(PistonStructureResolver.class)
public abstract class PistonFactoryBoundaryMixin {
    @Shadow @Final private Level level;
    @Shadow @Final private BlockPos pistonPos;
    @Shadow @Final private Direction pushDirection;
    @Shadow @Final private List<BlockPos> toPush;
    @Shadow @Final private List<BlockPos> toDestroy;

    @Inject(method = "resolve", at = @At("RETURN"), cancellable = true)
    private void dimparallel_factory$protectBoundary(CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() || !(level instanceof ServerLevel serverLevel)
                || FactoryProtection.permitsEnvironment(serverLevel, "piston")) {
            return;
        }
        for (BlockPos pos : toPush) {
            if (crosses(pistonPos, pos) || crosses(pistonPos, pos.relative(pushDirection))) {
                cir.setReturnValue(false);
                return;
            }
        }
        for (BlockPos pos : toDestroy) {
            if (crosses(pistonPos, pos)) { cir.setReturnValue(false); return; }
        }
    }

    private static boolean crosses(BlockPos a, BlockPos b) {
        return FactoryBoundary.crosses(a.getX(), a.getZ(), b.getX(), b.getZ());
    }
}
