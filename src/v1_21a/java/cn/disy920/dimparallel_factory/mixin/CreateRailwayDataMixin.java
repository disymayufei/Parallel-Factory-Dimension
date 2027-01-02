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
@Mixin(targets = "com.simibubi.create.content.trains.RailwaySavedData", remap = false)
abstract class CreateRailwayDataMixin {
    @Shadow private Map<?, ?> trackNetworks;
    @Shadow private Map<?, ?> signalEdgeGroups;
    @Shadow private Map<?, ?> trains;

    // The manager receives these maps when the overworld opens, before level workers start.
    @Inject(method = {"getTrackNetworks", "getSignalBlocks", "getTrains"}, at = @At("HEAD"))
    private void dimparallel_factory$publishRailways(CallbackInfoReturnable<Map<?, ?>> ci) {
        if (!(trackNetworks instanceof ConcurrentLookupMap)) {
            trackNetworks = new ConcurrentLookupMap<>(trackNetworks);
            signalEdgeGroups = new ConcurrentLookupMap<>(signalEdgeGroups);
            trains = new ConcurrentLookupMap<>(trains);
        }
    }
}
