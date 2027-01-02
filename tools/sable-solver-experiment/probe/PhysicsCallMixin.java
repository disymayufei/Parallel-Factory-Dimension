package clock.mixin;

import clock.PhysicsCalls;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the disposable test mod registers this hook. */
@Mixin(targets = "dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem", remap = false)
abstract class PhysicsCallMixin {
    @Inject(method = "tickPipelinePhysics", at = @At("HEAD"))
    private void clock$serverCall(ServerSubLevelContainer container, CallbackInfo ci) {
        PhysicsCalls.duringPhysics(container.getLevel());
    }
}
