package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.BoundMachine;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Shorten the pointer chain. Never cache the removed flag, even within one tick. */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$RebindableTickingBlockEntityWrapper", priority = 850)
abstract class TickerRemovalMixin {
    @Shadow private TickingBlockEntity ticker;
    @Unique private @Nullable TickingBlockEntity dimparallel_factory$originalTicker;
    @Unique private @Nullable BlockEntity dimparallel_factory$originalMachine;

    @Unique
    private static @Nullable BlockEntity dimparallel_factory$machineFor(TickingBlockEntity delegate) {
        if (delegate instanceof BoundMachine bound && delegate.getClass().getName().equals(
                "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")) {
            return bound.dimparallel_factory$directMachine();
        }
        return null;
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void dimparallel_factory$remember(CallbackInfo ci) {
        var initial = ticker;
        var machine = dimparallel_factory$machineFor(initial);
        if (machine != null) {
            dimparallel_factory$originalTicker = initial;
            dimparallel_factory$originalMachine = machine;
        }
    }

    // A block state change can replace the ticker while keeping the same machine.
    // The cached entity never changes identity. Drop both references permanently
    // on replacement, sleep or removal. Even a direct ticker write misses the cache.
    @Inject(method = "rebind", at = @At("RETURN"))
    private void dimparallel_factory$checkBinding(CallbackInfo ci) {
        var machine = dimparallel_factory$originalMachine;
        if (machine == null) {
            return;
        }
        var next = ticker;
        if (dimparallel_factory$machineFor(next) == machine) {
            dimparallel_factory$originalTicker = next;
        } else {
            dimparallel_factory$originalMachine = null;
            dimparallel_factory$originalTicker = null;
        }
    }

    @Redirect(method = "isRemoved", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/entity/TickingBlockEntity;isRemoved()Z"), require = 0)
    private boolean dimparallel_factory$removed(TickingBlockEntity current) {
        var machine = dimparallel_factory$originalMachine;
        return machine != null && current == dimparallel_factory$originalTicker
            ? machine.isRemoved() : current.isRemoved();
    }
}
