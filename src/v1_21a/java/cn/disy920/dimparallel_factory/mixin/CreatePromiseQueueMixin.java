package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.logistics.packagerLink.RequestPromise;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packagerLink.RequestPromiseQueue", remap = false)
abstract class CreatePromiseQueueMixin {
    @Shadow private Runnable onChanged;
    @Unique private int dimparallel_factory$notifications;

    // A restocker's callback can touch the world. Run it after releasing the queue.
    @WrapOperation(method = {"add", "forceClear", "itemEnteredSystem", "getTotalPromisedAndRemoveExpired"},
        at = @At(value = "INVOKE", target = "Ljava/lang/Runnable;run()V"))
    private void dimparallel_factory$defer(Runnable callback, Operation<Void> original) {
        dimparallel_factory$notifications++;
    }

    @Unique
    private <T> T dimparallel_factory$edit(Operation<T> original, Object... args) {
        int count = 0;
        Runnable callback = null;
        try {
            synchronized (this) {
                try {
                    return original.call(args);
                } finally {
                    count = dimparallel_factory$notifications;
                    dimparallel_factory$notifications = 0;
                    callback = onChanged;
                }
            }
        } finally {
            for (int i = 0; i < count; i++) {
                callback.run();
            }
        }
    }

    @WrapMethod(method = "add")
    private void dimparallel_factory$add(RequestPromise promise, Operation<Void> original) {
        dimparallel_factory$edit(original, promise);
    }

    @WrapMethod(method = "forceClear")
    private void dimparallel_factory$clear(ItemStack stack, Operation<Void> original) {
        dimparallel_factory$edit(original, stack);
    }

    @WrapMethod(method = "itemEnteredSystem")
    private void dimparallel_factory$receive(ItemStack stack, int count, Operation<Void> original) {
        dimparallel_factory$edit(original, stack, count);
    }

    @WrapMethod(method = "getTotalPromisedAndRemoveExpired")
    private int dimparallel_factory$total(ItemStack stack, int expiry, Operation<Integer> original) {
        return dimparallel_factory$edit(original, stack, expiry);
    }

    @WrapMethod(method = "setOnChanged")
    private void dimparallel_factory$callback(Runnable action, Operation<Void> original) {
        synchronized (this) {
            original.call(action);
        }
    }

    @WrapMethod(method = "flatten")
    private List<RequestPromise> dimparallel_factory$flatten(boolean sorted, Operation<List<RequestPromise>> original) {
        synchronized (this) {
            return original.call(sorted);
        }
    }

    @WrapMethod(method = "tick")
    private void dimparallel_factory$age(Operation<Void> original) {
        synchronized (this) {
            original.call();
        }
    }

    @WrapMethod(method = "isEmpty")
    private boolean dimparallel_factory$empty(Operation<Boolean> original) {
        synchronized (this) {
            return original.call();
        }
    }
}
