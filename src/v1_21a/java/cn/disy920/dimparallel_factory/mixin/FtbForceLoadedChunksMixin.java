package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** FTB Chunks 2101.1.22 assigns the cache field before filling the per-level maps. */
@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbchunks.data.ClaimedChunkManagerImpl", remap = false)
abstract class FtbForceLoadedChunksMixin {
    @Shadow @Mutable @Final private Map<Object, Object> claimedChunks;
    @Shadow private Map<?, ?> forceLoadedChunkCache;
    @Unique private final Object dimparallel_factory$rebuild = new Object();
    @Unique private volatile Map<?, ?> dimparallel_factory$published;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void dimparallel_factory$concurrentClaims(CallbackInfo ci) {
        // getAllClaimedChunks exposes a live, unmodifiable values view.
        claimedChunks = new ConcurrentHashMap<>(claimedChunks);
    }

    @WrapMethod(method = "getForceLoadedChunks()Ljava/util/Map;", require = 1)
    private Map<?, ?> dimparallel_factory$readSnapshot(Operation<Map<?, ?>> original) {
        var ready = dimparallel_factory$published;
        if (ready != null) {
            return ready;
        }
        synchronized (dimparallel_factory$rebuild) {
            if (dimparallel_factory$published == null) {
                // A failed build can leave FTB's original field partially populated.
                forceLoadedChunkCache = null;
                dimparallel_factory$published = original.call();
            }
            return dimparallel_factory$published;
        }
    }

    @WrapMethod(method = "clearForceLoadedCache", require = 1)
    private void dimparallel_factory$clearSnapshot(Operation<Void> original) {
        synchronized (dimparallel_factory$rebuild) {
            dimparallel_factory$published = null;
            original.call();
        }
    }

    @Inject(method = {"registerClaim", "unregisterClaim"}, at = @At("RETURN"), require = 2)
    private void dimparallel_factory$claimsChanged(CallbackInfo ci) {
        // If the write overlapped a traversal, discard its result before returning.
        synchronized (dimparallel_factory$rebuild) {
            dimparallel_factory$published = null;
        }
    }
}
