package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.LazyClockRequests;
import java.util.Map;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Both callbacks run before the packet class monitor is released. */
@Pseudo
@Mixin(targets = "net.pinkcats.createlazytick.Channel.ClockSyncPacket", remap = false)
abstract class LazyClockQueueMixin {
    @Shadow @Final private static Map<LazyClockTargetAccessor, ? extends Map<?, ?>> PENDING_REQUESTS;

    @Unique
    private static void dimparallel_factory$publishClockTargets() {
        LazyClockRequests.publish(PENDING_REQUESTS, target -> target.dimparallel_factory$clockPosition().asLong());
    }

    @Inject(method = "enqueuePendingRequest", at = @At("RETURN"), require = 1)
    private static void dimparallel_factory$clockEnqueued(CallbackInfo ci) {
        // Enqueue can purge expired requests even when rejecting a duplicate.
        dimparallel_factory$publishClockTargets();
    }

    @Inject(method = "takePendingRequest", at = @At("RETURN"), require = 1)
    private static void dimparallel_factory$clockTaken(CallbackInfoReturnable<?> cir) {
        if (cir.getReturnValue() != null) {
            dimparallel_factory$publishClockTargets();
        }
    }
}
