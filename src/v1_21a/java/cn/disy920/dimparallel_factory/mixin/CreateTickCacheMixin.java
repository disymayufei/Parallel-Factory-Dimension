package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** The values are concurrent, but timestamps and expiry form one transaction with them. */
@Pseudo
@Mixin(targets = "com.simibubi.create.foundation.utility.TickBasedCache", remap = false)
abstract class CreateTickCacheMixin {
    @Unique private final Object dimparallel_factory$cacheLock = new Object();
    @Shadow public abstract Object getIfPresent(Object key);

    @WrapMethod(method = "getIfPresent")
    private Object dimparallel_factory$lookup(Object key, Operation<Object> original) {
        synchronized (dimparallel_factory$cacheLock) {
            return original.call(key);
        }
    }

    @WrapMethod(method = "get")
    private Object dimparallel_factory$load(Object key, Callable<?> loader, Operation<Object> original)
            throws ExecutionException {
        Object present = getIfPresent(key);
        if (present != null) {
            return present;
        }

        // An inventory scan may call into another cache or another mod. Only publish under lock.
        Object loaded;
        try {
            loaded = loader.call();
        } catch (Exception failure) {
            throw new ExecutionException(failure);
        }
        synchronized (dimparallel_factory$cacheLock) {
            // Create checks again before storing. Concurrent callers must share the winning link cache.
            return original.call(key, (Callable<Object>) () -> loaded);
        }
    }

    @WrapMethod(method = "put")
    private void dimparallel_factory$put(Object key, Object value, Operation<Void> original) {
        synchronized (dimparallel_factory$cacheLock) {
            original.call(key, value);
        }
    }

    @WrapMethod(method = "invalidate")
    private void dimparallel_factory$invalidate(Object key, Operation<Void> original) {
        synchronized (dimparallel_factory$cacheLock) {
            original.call(key);
        }
    }

    @WrapMethod(method = {"invalidateAll()V", "cleanUp"})
    private void dimparallel_factory$clear(Operation<Void> original) {
        synchronized (dimparallel_factory$cacheLock) {
            original.call();
        }
    }

    @WrapMethod(method = "size")
    private long dimparallel_factory$size(Operation<Long> original) {
        synchronized (dimparallel_factory$cacheLock) {
            return original.call();
        }
    }
}
