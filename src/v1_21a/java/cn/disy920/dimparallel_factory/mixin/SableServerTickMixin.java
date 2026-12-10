package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;

/** 避免多个维度工作线程同时执行 Sable 的服务端物理更新。 */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer", remap = false)
public abstract class SableServerTickMixin {
    @Unique private static final Object dimparallel_factory$sableTickLock = new Object();

    @WrapMethod(method = "tick", remap = false)
    private void dimparallel_factory$serializeSableTick(Operation<Void> original) {
        if (cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.isEnabled()) {
            synchronized (dimparallel_factory$sableTickLock) { original.call(); }
        } else {
            original.call();
        }
    }
}
