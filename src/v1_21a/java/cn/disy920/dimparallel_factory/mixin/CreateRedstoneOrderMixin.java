package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.logistics.CreateOrders;
import com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterBlockEntity;
import com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterEffectPacket;
import net.createmod.catnip.platform.CatnipServices;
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
        if (CreateOrders.active() && device.getLevel() instanceof ServerLevel level) {
            device.lastRequestSucceeded = false;
            if (!device.encodedRequest.isEmpty() && !CreateOrders.submit(device, device.encodedRequest, device.encodedTargetAdress, null)) {
                var pos = device.getBlockPos();
                level.getServer().execute(() -> CatnipServices.NETWORK.sendToClientsAround(level, pos, 32,
                    new RedstoneRequesterEffectPacket(pos, false)));
            }
            ci.cancel();
        }
    }
}
