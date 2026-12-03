package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactorySablePacketGuard;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.network.packets.honey_glue.HoneyGlueChangeBoundsPacket", remap = false)
public abstract class SimulatedHoneyGlueProtectionMixin {
    @Inject(method = "handle", at = @At("HEAD"), cancellable = true, remap = false)
    private void dimparallel_factory$protectEdit(@Coerce Object context, CallbackInfo ci) {
        if (!FactorySablePacketGuard.mayUse(context, "place_block")
                || !FactorySablePacketGuard.mayUse(context, "break_block")) {
            ci.cancel();
        }
    }
}
