package navprobe.mixin;

import navprobe.NavigationProbe;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EmptyLevelChunk.class)
abstract class CountEmpty {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void count(CallbackInfo ci) {
        if (NavigationProbe.counting) {
            NavigationProbe.constructed++;
        }
    }
}
