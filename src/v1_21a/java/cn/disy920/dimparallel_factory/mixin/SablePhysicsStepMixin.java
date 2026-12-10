package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.SableStepChanges;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline", remap = false)
abstract class SablePhysicsStepMixin {
    @Shadow @Final private ServerLevel level;

    @WrapOperation(method = "physicsTick", at = @At(value = "INVOKE",
        target = "Ldev/ryanhcode/sable/physics/impl/rapier/Rapier3D;step(JD)V"))
    private void dimparallel_factory$step(long scene, double dt, Operation<Void> original) {
        SableStepChanges.step(level, () -> original.call(scene, dt));
    }
}
