package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Creeper.class)
public abstract class CreeperFactoryProtectionMixin {
    @Inject(method = "mobInteract", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$protectIgnition(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        var creeper = (Creeper) (Object) this;
        var held = player.getItemInHand(hand);
        if (creeper.level() instanceof ServerLevel level && player instanceof ServerPlayer serverPlayer
                && (held.is(Items.FLINT_AND_STEEL) || held.is(Items.FIRE_CHARGE))
                && !FactoryProtection.canPlayerPerformAt(level, serverPlayer, "prime_tnt")) {
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }
}
