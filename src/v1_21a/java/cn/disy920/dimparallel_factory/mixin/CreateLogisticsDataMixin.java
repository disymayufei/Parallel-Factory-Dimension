package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.ConcurrentLookupMap;
import java.util.Map;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packagerLink.LogisticsNetworkSavedData", remap = false)
abstract class CreateLogisticsDataMixin {
    @Shadow private Map<?, ?> logisticsNetworks;

    // Publish the same backing map to the manager for both new and reloaded saves.
    @Inject(method = "getLogisticsNetworks", at = @At("HEAD"))
    private void dimparallel_factory$publishNetworks(CallbackInfoReturnable<Map<?, ?>> ci) {
        if (!(logisticsNetworks instanceof ConcurrentLookupMap)) {
            logisticsNetworks = new ConcurrentLookupMap<>(logisticsNetworks);
        }
    }
}
