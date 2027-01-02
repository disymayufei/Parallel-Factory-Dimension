package clock.mixin;

import clock.OccupiedProbe;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class ResidentPacketMixin {
    @Inject(method = {"handleMovePlayer", "handleUseItemOn", "handleContainerClick", "handleSetCarriedItem"},
        at = @At("RETURN"))
    private void clock$packet(CallbackInfo ci) {
        OccupiedProbe.packet((ServerGamePacketListenerImpl)(Object)this, ci.getId());
    }
}
