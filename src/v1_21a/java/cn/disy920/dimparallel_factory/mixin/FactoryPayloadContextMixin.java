package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.FactoryPlayers;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.neoforged.neoforge.network.handling.ServerPayloadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ServerPayloadContext.class, remap = false)
abstract class FactoryPayloadContextMixin {
    @Inject(method = "enqueueWork(Ljava/lang/Runnable;)Ljava/util/concurrent/CompletableFuture;", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$enqueue(Runnable task, CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        var context = (ServerPayloadContext)(Object)this;
        CompletableFuture<Void> result = FactoryPlayers.payload(context.listener(), context.payloadId(), () -> {
            task.run();
            return null;
        });
        if (result != null) {
            cir.setReturnValue(result);
        }
    }

    @Inject(method = "enqueueWork(Ljava/util/function/Supplier;)Ljava/util/concurrent/CompletableFuture;", at = @At("HEAD"), cancellable = true)
    private <T> void dimparallel_factory$supply(Supplier<T> task, CallbackInfoReturnable<CompletableFuture<T>> cir) {
        var context = (ServerPayloadContext)(Object)this;
        var result = FactoryPlayers.payload(context.listener(), context.payloadId(), task);
        if (result != null) {
            cir.setReturnValue(result);
        }
    }
}
