package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ArmorStand.class)
public abstract class ArmorStandFactoryProtectionMixin {
    @Inject(method = "hurt", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$protectStand(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        if (!FactoryProtection.mayDamageDecoration((Entity) (Object) this, source)) {
            cir.setReturnValue(false);
        }
    }
}
