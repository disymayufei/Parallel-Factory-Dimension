package clock.mixin;

import clock.OccupiedProbe;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
abstract class ResidentPlayerMixin {
    @Inject(method = "doTick", at = @At("HEAD"))
    private void clock$gameplay(CallbackInfo ci) {
        OccupiedProbe.gameplay((ServerPlayer)(Object)this);
    }
}
