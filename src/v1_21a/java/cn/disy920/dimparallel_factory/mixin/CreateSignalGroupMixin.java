package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.ConcurrentLookupMap;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.trains.signal.SignalEdgeGroup", remap = false)
abstract class CreateSignalGroupMixin {
    @Shadow public Set<UUID> adjacent;
    @Shadow public Map<UUID, UUID> intersecting;
    @Shadow public Set<?> intersectingResolved;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void dimparallel_factory$connections(CallbackInfo ci) {
        adjacent = Collections.newSetFromMap(new ConcurrentLookupMap<>());
        intersecting = new ConcurrentLookupMap<>();
        intersectingResolved = Collections.newSetFromMap(new ConcurrentLookupMap<>());
    }
}
