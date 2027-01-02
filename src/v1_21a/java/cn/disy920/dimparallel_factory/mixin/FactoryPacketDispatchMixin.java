package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.FactoryPlayers;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.util.thread.BlockableEventLoop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PacketUtils.class)
abstract class FactoryPacketDispatchMixin {
    private static final String CHECK = "ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;"
        + "Lnet/minecraft/network/PacketListener;Lnet/minecraft/util/thread/BlockableEventLoop;)V";

    @ModifyArg(method = CHECK, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/util/thread/BlockableEventLoop;executeIfPossible(Ljava/lang/Runnable;)V"))
    private static Runnable dimparallel_factory$orderPacket(Runnable work,
            @Local(argsOnly = true) Packet<?> packet, @Local(argsOnly = true) PacketListener listener) {
        return FactoryPlayers.ordered(listener, packet, work);
    }

    @Inject(method = CHECK, at = @At("HEAD"), cancellable = true)
    private static void dimparallel_factory$authorizedPacket(Packet<?> packet, PacketListener listener,
            BlockableEventLoop<?> loop, CallbackInfo ci) {
        if (FactoryPlayers.handling(listener, packet, loop)) {
            ci.cancel();
        }
    }
}
