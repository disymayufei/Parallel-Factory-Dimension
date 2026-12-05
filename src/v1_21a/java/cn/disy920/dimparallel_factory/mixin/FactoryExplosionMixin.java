package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.performance.FactoryExplosionWork;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Explosion.class)
abstract class FactoryExplosionMixin {
    @Shadow @Final private Level level;
    @Shadow @Final @Mutable private float radius;
    @Shadow @Final private double x;
    @Shadow @Final private double y;
    @Shadow @Final private double z;
    @Unique private FactoryExplosionWork dimparallel_factory$work;

    @WrapMethod(method = "explode")
    private void dimparallel_factory$guard(Operation<Void> original) {
        if (!FactoryExplosionWork.applies(level)) {
            original.call();
            return;
        }
        radius = FactoryExplosionWork.radius(radius);
        if (radius == 0 || !FactoryExplosionWork.validPoint(x, y, z)) {
            return;
        }
        var previous = FactoryExplosionWork.current();
        var previousLocal = dimparallel_factory$work;
        dimparallel_factory$work = new FactoryExplosionWork(level);
        FactoryExplosionWork.use(dimparallel_factory$work);
        try {
            original.call();
        } finally {
            FactoryExplosionWork.use(previous);
            dimparallel_factory$work = previousLocal;
        }
    }

    @ModifyExpressionValue(method = "explode", at = @At(value = "FIELD",
        target = "Lnet/minecraft/world/level/Explosion;radius:F", ordinal = 0))
    private float dimparallel_factory$remainingRayEnergy(float original) {
        return dimparallel_factory$work != null && !dimparallel_factory$work.hasBlockSteps() ? 0 : original;
    }

    @WrapOperation(method = "explode", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;isInWorldBounds(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean dimparallel_factory$boundBlockRay(Level world, BlockPos pos, Operation<Boolean> original) {
        return (dimparallel_factory$work == null || dimparallel_factory$work.step(pos, x, y, z)) && original.call(world, pos);
    }

    @Inject(method = "getSeenPercent", at = @At("HEAD"), cancellable = true)
    private static void dimparallel_factory$boundedExposure(Vec3 center, Entity entity, CallbackInfoReturnable<Float> ci) {
        if (FactoryExplosionWork.applies(entity.level())) {
            ci.setReturnValue(FactoryExplosionWork.exposure(center, entity));
        }
    }
}
