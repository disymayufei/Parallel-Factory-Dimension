package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TntBlock.class)
public abstract class TntProjectileFactoryProtectionMixin {
    @Inject(method = "onProjectileHit", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$protectTnt(Level level, BlockState state, BlockHitResult hit, Projectile projectile, CallbackInfo ci) {
        if (level instanceof ServerLevel server && projectile.isOnFire()
                && projectile.getOwner() instanceof ServerPlayer player
                && !FactoryProtection.canPlayerPerformAt(server, player, "prime_tnt")) {
            ci.cancel();
        }
    }
}
