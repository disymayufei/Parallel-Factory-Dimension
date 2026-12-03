package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactorySablePacketGuard;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.network.packets.AssemblePacket", remap = false)
public abstract class SimulatedAssemblerProtectionMixin {
    @Inject(method = "handle", at = @At("HEAD"), cancellable = true, remap = false)
    private void dimparallel_factory$protectAssembler(@Coerce Object context, CallbackInfo ci) {
        if (!FactorySablePacketGuard.mayUse(context, "use_block")
                || !FactorySablePacketGuard.mayUse(context, "break_block")
                || !FactorySablePacketGuard.mayUse(context, "place_block")) {
            ci.cancel();
        }
    }
}
