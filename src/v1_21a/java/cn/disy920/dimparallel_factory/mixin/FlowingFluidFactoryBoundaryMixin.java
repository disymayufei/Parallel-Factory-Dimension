package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.FactoryBoundary;
import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 流体跨越 256 格工厂区域边界时才检查此权限。 */
@Mixin(FlowingFluid.class)
public abstract class FlowingFluidFactoryBoundaryMixin {
    @Inject(method = "canPassThroughWall", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$checkFactoryBoundary(Direction direction, BlockGetter world,
            BlockPos from, BlockState fromState, BlockPos to, BlockState toState,
            CallbackInfoReturnable<Boolean> cir) {
        if (world instanceof ServerLevel level
                && FactoryBoundary.crosses(from.getX(), from.getZ(), to.getX(), to.getZ())
                && !FactoryProtection.permitsEnvironment(level, "fluid")) {
            cir.setReturnValue(false);
        }
    }
}
