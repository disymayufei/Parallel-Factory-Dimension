package probe.mixin;

import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import probe.StepIsolationProbe;

@Mixin(targets = "dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline", remap = false)
abstract class StepProbeMixin {
    @Shadow @Final private ServerLevel level;

    @Inject(method = "physicsTick", at = @At("HEAD"))
    private void probe$insideStep(double dt, CallbackInfo ci) {
        StepIsolationProbe.insideStep(level);
    }
}
