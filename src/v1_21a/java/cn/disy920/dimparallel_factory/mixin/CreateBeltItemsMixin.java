package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.belt.BeltHelper", remap = false)
abstract class CreateBeltItemsMixin {
    @Shadow public static Map<?, ?> uprightCache;

    @Inject(method = "<clinit>", at = @At("TAIL"))
    private static void dimparallel_factory$publishCache(CallbackInfo ci) {
        uprightCache = new ConcurrentHashMap<>(uprightCache);
    }

    // Capability providers may call mod code. Do not run them under a map bin lock.
    @WrapOperation(method = "isItemUpright", at = @At(value = "INVOKE",
        target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"))
    private static Object dimparallel_factory$checkItem(Map<Object, Object> cache, Object item,
            Function<Object, Object> compute, Operation<Object> original) {
        var cached = cache.get(item);
        if (cached != null) {
            return cached;
        }
        var value = compute.apply(item);
        var prior = cache.putIfAbsent(item, value);
        return prior == null ? value : prior;
    }
}
