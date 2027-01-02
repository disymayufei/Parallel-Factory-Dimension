package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "top.theillusivec4.curios.common.event.CuriosEventHandler", remap = false)
abstract class CuriosMaskMixin {
    // The cache is cleared at 500 entries. Snapshot the pair before another level can evict it.
    @WrapOperation(method = "enderManAnger", require = 1, at = @At(value = "INVOKE",
        target = "Ljava/util/Map;containsKey(Ljava/lang/Object;)Z"))
    private boolean dimparallel_factory$lookup(Map<?, ?> map, Object key, Operation<Boolean> original,
            @Share("pair") LocalRef<Object> pair) {
        pair.set(map.get(key));
        return pair.get() != null;
    }

    @WrapOperation(method = "enderManAnger", require = 1, at = @At(value = "INVOKE",
        target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object dimparallel_factory$read(Map<?, ?> map, Object key, Operation<Object> original,
            @Share("pair") LocalRef<Object> pair) {
        return pair.get();
    }
}
