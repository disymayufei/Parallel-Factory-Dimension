package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.WitherSkullBlock;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WitherSkullBlock.class)
public abstract class WitherFactoryProtectionMixin {
    @Inject(method = "checkSpawn(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/SkullBlockEntity;)V",
        at = @At("HEAD"), cancellable = true)
    private static void dimparallel_factory$protectSummon(Level level, BlockPos pos, SkullBlockEntity skull, CallbackInfo ci) {
        if (!FactoryProtection.permitsEnvironment(level, "wither_spawn")
                || !FactoryProtection.permitsEnvironment(level, "wither_enter")) {
            ci.cancel();
        }
    }
}
