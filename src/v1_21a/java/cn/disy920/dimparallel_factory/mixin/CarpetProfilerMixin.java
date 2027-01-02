package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "carpet.utils.CarpetProfiler", remap = false)
abstract class CarpetProfilerMixin {
    @WrapOperation(method = {"end_current_section", "end_current_entity_section"}, require = 3,
        at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/objects/Object2LongOpenHashMap;addTo(Ljava/lang/Object;J)J"))
    private static long dimparallel_factory$record(Object2LongOpenHashMap<?> table, Object key, long value,
                                                   Operation<Long> original) {
        synchronized (table) {
            return original.call(table, key, value);
        }
    }
}
