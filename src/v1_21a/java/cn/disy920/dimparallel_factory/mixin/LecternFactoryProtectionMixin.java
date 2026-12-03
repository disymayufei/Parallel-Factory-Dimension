package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.LecternMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LecternMenu.class)
public abstract class LecternFactoryProtectionMixin {
    @Inject(method = "clickMenuButton", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$protectBook(Player player, int button, CallbackInfoReturnable<Boolean> cir) {
        if (button == 3 && player instanceof ServerPlayer serverPlayer
                && !FactoryProtection.canPlayerPerform(serverPlayer, "take_book")) {
            cir.setReturnValue(false);
        }
    }
}
