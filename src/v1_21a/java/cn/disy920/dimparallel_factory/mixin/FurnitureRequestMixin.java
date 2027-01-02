package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** REQUESTED_DATA is a ConcurrentHashMap key set. Only the caller that inserts the ID loads it. */
@Pseudo
@Mixin(targets = "net.conczin.immersive_furniture.data.FurnitureDataManager", remap = false)
abstract class FurnitureRequestMixin {
    private static final String LOOKUP = "getData(Lnet/minecraft/resources/ResourceLocation;)Lnet/conczin/immersive_furniture/data/FurnitureData;";

    @WrapOperation(method = LOOKUP, require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Ljava/util/Set;contains(Ljava/lang/Object;)Z"))
    private static boolean dimparallel_factory$alreadyRequested(Set<Object> requests, Object id, Operation<Boolean> original) {
        return !requests.add(id);
    }

    @WrapOperation(method = LOOKUP, require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Ljava/util/Set;add(Ljava/lang/Object;)Z"))
    private static boolean dimparallel_factory$alreadyAdded(Set<?> requests, Object id, Operation<Boolean> original) {
        return true;
    }
}
