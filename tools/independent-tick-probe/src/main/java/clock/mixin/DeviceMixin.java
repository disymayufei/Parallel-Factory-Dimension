package clock.mixin;

import clock.CreatePulse;
import cn.disy920.dimparallel_factory.logistics.CreateOrders;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = CreateOrders.class, remap = false)
abstract class DeviceMixin {
    @Inject(method = "updateDevice", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER,
        target = "Lcom/simibubi/create/content/logistics/redstoneRequester/RedstoneRequesterBlockEntity;lastRequestSucceeded:Z"))
    private static void clock$receipt(CallbackInfo ci) {
        CreatePulse.acknowledged();
    }
}
