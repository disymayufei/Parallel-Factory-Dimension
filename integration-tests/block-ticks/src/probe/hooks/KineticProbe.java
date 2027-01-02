package probe.hooks;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import probe.KineticCheck;

@Mixin(targets = "dev.khloeleclair.create.additionallogistics.common.content.kinetics.lazy.base.AbstractLowEntityKineticBlockEntity",
    remap = false)
abstract class KineticProbe {
    @Inject(method = "updateDirty", at = @At(value = "INVOKE", target = "Ljava/util/Set;clear()V"))
    private static void afterSnapshot(CallbackInfo ci) {
        KineticCheck.interleave();
    }

    @Inject(method = "walkBlocks(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Ldev/khloeleclair/create/additionallogistics/common/content/kinetics/lazy/base/AbstractLowEntityKineticBlockEntity$WalkResult;",
        at = @At("HEAD"))
    private static void record(Level level, BlockPos pos, CallbackInfoReturnable<?> cir) {
        KineticCheck.record(level, pos);
    }
}
