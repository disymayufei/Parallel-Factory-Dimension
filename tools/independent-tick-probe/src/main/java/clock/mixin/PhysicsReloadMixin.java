package clock.mixin;

import clock.PhysicsReloadProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.end_sea.EndSeaPhysicsData$ReloadListener", remap = false)
abstract class PhysicsReloadMixin {
    @Inject(method = "apply(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;"
        + "Lnet/minecraft/util/profiling/ProfilerFiller;)V", at = @At(value = "INVOKE",
        target = "Ljava/util/Map;entrySet()Ljava/util/Set;"))
    private void clock$reload(CallbackInfo ci) {
        PhysicsReloadProbe.applying();
    }
}
