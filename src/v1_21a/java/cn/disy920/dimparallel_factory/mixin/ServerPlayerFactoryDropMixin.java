package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
public abstract class ServerPlayerFactoryDropMixin {
    @Inject(method = "drop(Z)Z", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$protectDrop(boolean entireStack, CallbackInfoReturnable<Boolean> cir) {
        if (!FactoryProtection.canPlayerPerform((ServerPlayer) (Object) this, "drop_item")) {
            cir.setReturnValue(false);
        }
    }
}
