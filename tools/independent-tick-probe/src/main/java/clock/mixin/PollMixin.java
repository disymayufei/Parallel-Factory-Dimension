package clock.mixin;

import clock.ClockProbe;
import net.minecraft.server.level.ServerChunkCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerChunkCache.class)
abstract class PollMixin {
    @Inject(method = "pollTask", at = @At("HEAD"))
    private void clock$observe(CallbackInfoReturnable<Boolean> ci) {
        ClockProbe.polling(((ServerChunkCache)(Object)this).getLevel());
    }
}
