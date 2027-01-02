package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.ConcurrentLookupMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.trains.graph.TrackGraph", remap = false)
abstract class CreateTrackGraphMixin {
    @Shadow Map<?, ?> nodes;
    @Shadow Map<?, ?> nodesById;
    @Shadow Map<?, ?> bounds;
    @Shadow Map<?, ?> connectionsByNode;
    @Shadow List<?> deferredIntersectionUpdates;

    @Inject(method = "<init>(Ljava/util/UUID;)V", at = @At("TAIL"))
    private void dimparallel_factory$graphIndexes(CallbackInfo ci) {
        nodes = new ConcurrentLookupMap<>(nodes);
        nodesById = new ConcurrentLookupMap<>(nodesById);
        bounds = new ConcurrentLookupMap<>(bounds);
        // TrackNode in Create 6.0.10 uses Object identity for equals and hashCode.
        connectionsByNode = new ConcurrentLookupMap<>(connectionsByNode);
        // Enqueued by workers, consumed only in the separate overworld phase.
        deferredIntersectionUpdates = Collections.synchronizedList(deferredIntersectionUpdates);
    }

    @ModifyArg(method = "putConnection", index = 1, at = @At(value = "INVOKE",
        target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"))
    private Function<?, ?> dimparallel_factory$edges(Function<?, ?> original) {
        return node -> new ConcurrentLookupMap<>();
    }
}
