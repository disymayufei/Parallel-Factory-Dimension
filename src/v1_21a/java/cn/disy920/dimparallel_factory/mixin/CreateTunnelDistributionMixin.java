package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.simibubi.create.content.logistics.tunnel.BrassTunnelBlockEntity;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = BrassTunnelBlockEntity.class, remap = false)
abstract class CreateTunnelDistributionMixin {
    // Create 6.0.10 用两张静态表暂存本次试插入的结果。工作线程各次调用独立，
    // 包括同一线程重入的情况。主线程仍可独占原表，不需要跨维度加锁。
    @ModifyExpressionValue(method = "distribute", at = @At(value = "FIELD",
        target = "Lcom/simibubi/create/content/logistics/tunnel/BrassTunnelBlockEntity;distributed:Ljava/util/Map;"))
    private Map<?, ?> dimparallel_factory$localDistribution(Map<?, ?> original,
            @Share("distribution") LocalRef<Map<?, ?>> local) {
        if (!DimensionTickCoordinator.isParallelThread()) {
            return original;
        }
        if (local.get() == null) {
            local.set(new IdentityHashMap<>(4));
        }
        return local.get();
    }

    @ModifyExpressionValue(method = "distribute", at = @At(value = "FIELD",
        target = "Lcom/simibubi/create/content/logistics/tunnel/BrassTunnelBlockEntity;full:Ljava/util/Set;"))
    private Set<?> dimparallel_factory$localFullOutputs(Set<?> original,
            @Share("fullOutputs") LocalRef<Set<?>> local) {
        if (!DimensionTickCoordinator.isParallelThread()) {
            return original;
        }
        if (local.get() == null) {
            local.set(new HashSet<>(4));
        }
        return local.get();
    }
}
