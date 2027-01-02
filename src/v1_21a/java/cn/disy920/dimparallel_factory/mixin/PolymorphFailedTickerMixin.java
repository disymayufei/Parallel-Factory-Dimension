package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.MachineRecipeContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
abstract class PolymorphFailedTickerMixin {
    @Shadow @Final private BlockEntity blockEntity;

    // NeoForge may log and remove the machine instead of propagating the
    // failure. Clear it before either branch can reuse the current thread.
    @Inject(method = "tick", require = 1, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/CrashReport;forThrowable(Ljava/lang/Throwable;Ljava/lang/String;)Lnet/minecraft/CrashReport;"))
    private void dimparallel_factory$discardFailedMachine(CallbackInfo ci) {
        var level = blockEntity.getLevel();
        if (level != null && level.getRecipeManager() instanceof MachineRecipeContext context) {
            context.dimparallel_factory$clearFailedMachine(blockEntity);
        }
    }
}
