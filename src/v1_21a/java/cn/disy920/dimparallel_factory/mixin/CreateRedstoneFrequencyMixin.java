package cn.disy920.dimparallel_factory.mixin;

import java.util.Collections;
import java.util.Map;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler$Frequency", remap = false)
abstract class CreateRedstoneFrequencyMixin {
    @Shadow @Final @Mutable private static Map<?, ?> simpleFrequencies;

    @Inject(method = "<clinit>", at = @At("TAIL"))
    private static void dimparallel_factory$publishCache(CallbackInfo ci) {
        simpleFrequencies = Collections.synchronizedMap(simpleFrequencies);
    }
}
