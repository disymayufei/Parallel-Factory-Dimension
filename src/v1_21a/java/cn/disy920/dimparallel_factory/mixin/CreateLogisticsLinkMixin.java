package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.CreateLogisticsEndpoint;
import java.util.UUID;
import java.util.Objects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour", remap = false)
abstract class CreateLogisticsLinkMixin implements CreateLogisticsEndpoint {
    @Shadow public UUID freqId;
    @Shadow private boolean global;
    @Shadow public int redstonePower;
    @Unique private UUID dimparallel_factory$lastNetwork;

    @Inject(method = {"initialize", "redstonePowerChanged"}, at = @At("RETURN"))
    private void dimparallel_factory$trackFrequency(CallbackInfo ci) {
        dimparallel_factory$lastNetwork = global && redstonePower == 15 ? null : freqId;
        dimparallel_factory$updateEndpoint(dimparallel_factory$lastNetwork, global);
    }

    @Inject(method = "lazyTick", at = @At("RETURN"))
    private void dimparallel_factory$checkFrequency(CallbackInfo ci) {
        UUID network = global && redstonePower == 15 ? null : freqId;
        if (!Objects.equals(network, dimparallel_factory$lastNetwork)) {
            dimparallel_factory$lastNetwork = network;
            dimparallel_factory$updateEndpoint(network, global);
        }
    }
}
