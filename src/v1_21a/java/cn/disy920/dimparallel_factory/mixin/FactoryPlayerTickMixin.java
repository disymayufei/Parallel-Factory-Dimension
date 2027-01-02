package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.FactoryPlayers;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import java.util.function.Consumer;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class FactoryPlayerTickMixin extends ServerCommonPacketListenerImpl {
    private FactoryPlayerTickMixin(MinecraftServer server, Connection connection, CommonListenerCookie cookie) {
        super(server, connection, cookie);
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$keepAlive(CallbackInfo ci) {
        if (FactoryPlayers.handlesConnection((ServerGamePacketListenerImpl)(Object)this)) {
            keepConnectionAlive();
            ci.cancel();
        }
    }

    @Inject(method = "onDisconnect", at = @At("HEAD"))
    private void dimparallel_factory$beforeDisconnect(DisconnectionDetails reason, CallbackInfo ci) {
        FactoryPlayers.release(((ServerGamePacketListenerImpl)(Object)this).player);
    }

    @ModifyArg(method = "tryHandleChat", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/MinecraftServer;execute(Ljava/lang/Runnable;)V"))
    private Runnable dimparallel_factory$orderCommand(Runnable action) {
        return FactoryPlayers.command(this, action);
    }

    @ModifyArg(method = {"handleSignUpdate", "handleEditBook"}, at = @At(value = "INVOKE",
        target = "Ljava/util/concurrent/CompletableFuture;thenAcceptAsync(Ljava/util/function/Consumer;"
            + "Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"), index = 0)
    private <T> Consumer<T> dimparallel_factory$orderFilteredText(Consumer<T> action) {
        return FactoryPlayers.filtered(this, action);
    }

    @Inject(method = "teleport(DDDFFLjava/util/Set;)V", at = @At("HEAD"))
    private void dimparallel_factory$beforeTeleport(CallbackInfo ci) {
        if (FactoryPlayers.enabled()) {
            IndependentFactories.acquire(((ServerGamePacketListenerImpl)(Object)this).player.serverLevel());
        }
    }
}
