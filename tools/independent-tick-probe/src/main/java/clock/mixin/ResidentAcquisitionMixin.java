package clock.mixin;

import clock.OccupiedProbe;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "cn.disy920.dimparallel_factory.core.IndependentFactories", remap = false)
abstract class ResidentAcquisitionMixin {
    @Inject(method = "acquire", at = @At("HEAD"))
    private static void clock$acquire(ServerLevel world, CallbackInfo ci) {
        OccupiedProbe.acquire(world);
    }
}
