package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.performance.FactoryExplosionWork;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockGetter.class)
interface ExplosionClipTraversalMixin {
    @Inject(method = "traverseBlocks", at = @At("HEAD"))
    private static <T, C> void dimparallel_factory$checkExposureRay(Vec3 from, Vec3 to, C context,
            BiFunction<C, BlockPos, T> visit, Function<C, T> miss, CallbackInfoReturnable<T> ci) {
        FactoryExplosionWork.checkTraversal(from, to);
    }
}
