package probe.fault;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import io.github.nbcss.createfactorycontroller.content.component.gauge.VirtualGaugeBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import probe.controller.ControllerProbe;

@Mixin(value = VirtualGaugeBehaviour.class, remap = false)
abstract class ControllerThreadProbe {
    @Inject(method = "tick", at = @At("HEAD"))
    private void recordTick(CallbackInfo ci) {
        (DimensionTickCoordinator.isParallelThread() ? ControllerProbe.workers : ControllerProbe.serial).incrementAndGet();
    }

    @Inject(method = "addPromise", at = @At("HEAD"))
    private void recordOrder(CallbackInfo ci) {
        ControllerProbe.dispatches.incrementAndGet();
        if (DimensionTickCoordinator.isParallelThread()) {
            ControllerProbe.workerDispatches.incrementAndGet();
        }
    }
}
