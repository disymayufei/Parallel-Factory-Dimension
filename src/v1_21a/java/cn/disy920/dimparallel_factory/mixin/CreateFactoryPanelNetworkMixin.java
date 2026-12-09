package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.CreateLogisticsEndpoint;
import cn.disy920.dimparallel_factory.logistics.CreateOrders;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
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
@Mixin(targets = "com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour", remap = false)
abstract class CreateFactoryPanelNetworkMixin implements CreateLogisticsEndpoint {
    @Shadow public UUID network;
    @Shadow public boolean active;
    @Unique private UUID dimparallel_factory$lastNetwork;

    @Unique
    private UUID dimparallel_factory$synchronousNetwork() {
        if (CreateOrders.active() && ((Object)this).getClass() == FactoryPanelBehaviour.class) {
            // Native order reads are snapshots or coordinated jobs. Addon panels may still read live peers.
            return null;
        }
        return active ? network : null;
    }

    @Inject(method = {"initialize", "setNetwork", "enable", "disable"}, at = @At("RETURN"))
    private void dimparallel_factory$trackPanel(CallbackInfo ci) {
        dimparallel_factory$lastNetwork = dimparallel_factory$synchronousNetwork();
        dimparallel_factory$updateEndpoint(dimparallel_factory$lastNetwork, false);
    }

    @Inject(method = "lazyTick", at = @At("RETURN"))
    private void dimparallel_factory$checkPanel(CallbackInfo ci) {
        UUID current = dimparallel_factory$synchronousNetwork();
        if (!Objects.equals(current, dimparallel_factory$lastNetwork)) {
            dimparallel_factory$lastNetwork = current;
            dimparallel_factory$updateEndpoint(current, false);
        }
    }
}
