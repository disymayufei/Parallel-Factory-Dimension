package cn.disy920.dimparallel_factory.mixin;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.trains.display.FlapDisplaySection", remap = false)
abstract class CreateFlapCyclesMixin {
    @Shadow @Final @Mutable static Map<?, ?> LOADED_FLAP_CYCLES;

    @Inject(method = "<clinit>", at = @At("TAIL"))
    private static void dimparallel_factory$publishCache(CallbackInfo ci) {
        LOADED_FLAP_CYCLES = new ConcurrentHashMap<>(LOADED_FLAP_CYCLES);
    }
}
