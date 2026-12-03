package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
public abstract class ContainerFactoryDropMixin {
    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$protectDrop(int slot, int button, ClickType type, Player player, CallbackInfo ci) {
        boolean mayDrop = type == ClickType.THROW || (slot == -999 && (type == ClickType.PICKUP || type == ClickType.QUICK_MOVE));
        if (mayDrop && player instanceof ServerPlayer serverPlayer
                && !FactoryProtection.canPlayerPerform(serverPlayer, "drop_item")) {
            ((AbstractContainerMenu) (Object) this).sendAllDataToRemote();
            ci.cancel();
        }
    }
}
