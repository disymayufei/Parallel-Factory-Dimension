package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "com.hlysine.create_power_loader.content.WeakCollection", remap = false)
abstract class PowerLoaderRegistryMixin {
    @WrapMethod(method = {"add(Ljava/lang/Object;)Z", "remove(Ljava/lang/Object;)Z"}, require = 0)
    private boolean dimparallel_factory$change(Object loader, Operation<Boolean> original) {
        synchronized (this) {
            return original.call(loader);
        }
    }
}
