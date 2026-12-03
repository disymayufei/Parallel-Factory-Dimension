package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactorySablePacketGuard;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.network.packets.PlaceMergingGluePacket", remap = false)
public abstract class SimulatedMergingGlueProtectionMixin {
    @Shadow
    public abstract net.minecraft.core.BlockPos parentPos();

    @Shadow
    public abstract net.minecraft.core.BlockPos childPos();

    @Shadow
    public abstract net.minecraft.core.Direction parentFacing();

    @Shadow
    public abstract net.minecraft.core.Direction childFacing();

    @Inject(method = "handle", at = @At("HEAD"), cancellable = true, remap = false)
    private void dimparallel_factory$protectGlue(@Coerce Object context, CallbackInfo ci) {
        if (!FactorySablePacketGuard.mayUse(context, "place_block")
                || !FactorySablePacketGuard.mayReplaceBlocks(context, parentPos().relative(parentFacing()), childPos().relative(childFacing()))) {
            ci.cancel();
        }
    }
}
