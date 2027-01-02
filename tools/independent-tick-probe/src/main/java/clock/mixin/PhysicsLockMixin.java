package clock.mixin;

import clock.PhysicsLockProbe;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The server subclass calls super.tick() inside the production Sable lock. */
@Pseudo
@Mixin(targets="dev.ryanhcode.sable.api.sublevel.SubLevelContainer", remap=false)
abstract class PhysicsLockMixin {
    @Inject(method="tick", at=@At("HEAD"))
    private void clock$underLock(CallbackInfo ci) {
        PhysicsLockProbe.underLock(((SubLevelContainer)(Object)this).getLevel());
    }
}

@Mixin(value = cn.disy920.dimparallel_factory.core.IndependentFactories.class, remap = false)
abstract class PhysicsQueueMixin {
    @Inject(method = "lockPhysics", at = @At("HEAD"), require = 1)
    private static void clock$enterQueue(CallbackInfo ci) {
        PhysicsLockProbe.attempt();
    }
}
