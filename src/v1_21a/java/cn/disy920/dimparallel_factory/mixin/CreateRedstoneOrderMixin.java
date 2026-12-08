package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.logistics.CreateOrders;
import com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterBlockEntity;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = RedstoneRequesterBlockEntity.class, remap = false)
abstract class CreateRedstoneOrderMixin {
    @Inject(method = "triggerRequest", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$onPulse(CallbackInfo ci) {
        var device = (RedstoneRequesterBlockEntity)(Object)this;
        if (CreateOrders.active() && device.getLevel() instanceof ServerLevel) {
            device.lastRequestSucceeded = false;
            CreateOrders.submit(device, device.encodedRequest, device.encodedTargetAdress, null);
            ci.cancel();
        }
    }
}
