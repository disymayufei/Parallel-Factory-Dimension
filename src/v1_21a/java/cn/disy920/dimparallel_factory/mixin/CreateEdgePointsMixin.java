package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.ConcurrentLookupMap;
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
@Mixin(targets = "com.simibubi.create.content.trains.graph.EdgePointStorage", remap = false)
abstract class CreateEdgePointsMixin {
    @Shadow private Map<?, ?> pointsByType;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void dimparallel_factory$types(CallbackInfo ci) {
        pointsByType = new ConcurrentLookupMap<>(pointsByType);
    }

    @ModifyArg(method = "getMap", index = 1, at = @At(value = "INVOKE",
        target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"))
    private Function<?, ?> dimparallel_factory$points(Function<?, ?> original) {
        return type -> new ConcurrentLookupMap<>();
    }
}
