package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.thread.BlockableEventLoop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only a dimension worker posting to the server that owns its level uses this handoff. */
@Mixin(BlockableEventLoop.class)
abstract class FactoryServerTasksMixin {
    @Inject(method = "execute(Ljava/lang/Runnable;)V", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$execute(Runnable action, CallbackInfo ci) {
        if ((Object)this instanceof MinecraftServer server && IndependentFactories.routeServerTask(server, action, false)) {
            ci.cancel();
        }
    }

    @Inject(method = "executeBlocking", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$call(Runnable action, CallbackInfo ci) {
        if ((Object)this instanceof MinecraftServer server && IndependentFactories.routeServerTask(server, action, true)) {
            ci.cancel();
        }
    }
}
