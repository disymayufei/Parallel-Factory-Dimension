package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.ConcurrentLookupMap;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.logistics.packagerLink.RequestPromiseQueue;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packagerLink.GlobalLogisticsManager", remap = false)
abstract class CreateLogisticsManagerMixin {
    @Shadow public Map<?, ?> logisticsNetworks;
    @Unique private final Object[] dimparallel_factory$linkLocks = new Object[128];

    @Inject(method = "<init>", at = @At("TAIL"))
    private void dimparallel_factory$initLinks(CallbackInfo ci) {
        logisticsNetworks = new ConcurrentLookupMap<>(logisticsNetworks);
        for (int i = 0; i < dimparallel_factory$linkLocks.length; i++) {
            dimparallel_factory$linkLocks[i] = new Object();
        }
    }

    // Removing the final link and adding the first one must be atomic for a frequency.
    @Unique
    private Object dimparallel_factory$lock(UUID id) {
        int hash = id == null ? 0 : id.hashCode();
        return dimparallel_factory$linkLocks[hash & (dimparallel_factory$linkLocks.length - 1)];
    }

    @WrapMethod(method = "linkAdded")
    private void dimparallel_factory$add(UUID id, GlobalPos pos, UUID owner, Operation<Void> original) {
        synchronized (dimparallel_factory$lock(id)) {
            original.call(id, pos, owner);
        }
    }

    @WrapMethod(method = {"linkLoaded", "linkRemoved", "linkInvalidated"})
    private void dimparallel_factory$update(UUID id, GlobalPos pos, Operation<Void> original) {
        synchronized (dimparallel_factory$lock(id)) {
            original.call(id, pos);
        }
    }

    @WrapMethod(method = "getUnloadedLinkCount")
    private int dimparallel_factory$count(UUID id, Operation<Integer> original) {
        synchronized (dimparallel_factory$lock(id)) {
            return original.call(id);
        }
    }

    @WrapMethod(method = "getQueuedPromises")
    private RequestPromiseQueue dimparallel_factory$queue(UUID id, Operation<RequestPromiseQueue> original) {
        synchronized (dimparallel_factory$lock(id)) {
            return original.call(id);
        }
    }

    @WrapMethod(method = "hasQueuedPromises")
    private boolean dimparallel_factory$hasQueue(UUID id, Operation<Boolean> original) {
        synchronized (dimparallel_factory$lock(id)) {
            return original.call(id);
        }
    }
}
