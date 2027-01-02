package cn.disy920.dimparallel_factory.mixin;

import com.google.common.collect.MapMaker;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.createmod.catnip.data.WorldAttached", remap = false)
abstract class CreateWorldAttachedMixin {
    @Shadow @Final @Mutable private Map<LevelAccessor, Object> attached;
    @Shadow @Final private Function<LevelAccessor, Object> factory;
    @Shadow static List<?> allMaps;

    // Register the concurrent map itself with invalidateWorld, not the old WeakHashMap.
    @Inject(method = "<init>", at = @At(value = "FIELD",
        target = "Lnet/createmod/catnip/data/WorldAttached;allMaps:Ljava/util/List;"))
    private void dimparallel_factory$weakWorldKeys(CallbackInfo ci) {
        attached = new MapMaker().weakKeys().makeMap();
    }

    // The fast path remains a single read. Factories may call other attachments.
    @Inject(method = "get", at = @At(value = "INVOKE",
        target = "Ljava/util/function/Function;apply(Ljava/lang/Object;)Ljava/lang/Object;"), cancellable = true)
    private void dimparallel_factory$publish(LevelAccessor world, CallbackInfoReturnable<Object> ci) {
        Object value = factory.apply(world);
        Object previous = value == null ? null : attached.putIfAbsent(world, value);
        ci.setReturnValue(previous == null ? value : previous);
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
    private boolean dimparallel_factory$register(List<?> maps, Object reference, Operation<Boolean> original) {
        synchronized (maps) {
            return original.call(maps, reference);
        }
    }

    @WrapMethod(method = "invalidateWorld")
    private static void dimparallel_factory$unload(LevelAccessor world, Operation<Void> original) {
        synchronized (allMaps) {
            original.call(world);
        }
    }
}
