package cn.disy920.dimparallel_factory.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ServerWarashi has one sampling stack for the thread provided to activate(). */
@Pseudo
@Mixin(targets = "com.moepus.serverwarashi.common.modules.performance.sampling.PerfWorkTracker", remap = false)
abstract class WarashiTrackerMixin {
    @Shadow private static volatile Thread serverThread;

    @Inject(method = {"enterChunk", "enterEntity", "enterBlockEntity", "exitBlockEntity", "enterHandler", "exit"},
        at = @At("HEAD"), cancellable = true, require = 6)
    private static void dimparallel_factory$ownerOnly(CallbackInfoReturnable<Boolean> result) {
        if (Thread.currentThread() != serverThread) {
            result.setReturnValue(false);
        }
    }
}
