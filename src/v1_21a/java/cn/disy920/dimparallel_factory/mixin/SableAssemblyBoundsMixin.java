package cn.disy920.dimparallel_factory.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A save or a directory query can take ownership before the first local tick. */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.SubLevelAssemblyHelper", remap = false)
abstract class SableAssemblyBoundsMixin {
    @Inject(method = "assembleBlocks", require = 1, at = @At("RETURN"))
    private static void dimparallel_factory$publishBounds(CallbackInfoReturnable<?> result) {
        if (result.getReturnValue() instanceof SableBoundsAccessor ship && !ship.dimparallel_factory$removed()) {
            // The final pose and the plot are both available now. Seed the previous box too,
            // so interpolation never sweeps from the world origin to the assembled ship.
            ship.dimparallel_factory$updateBounds();
            ship.dimparallel_factory$copyBounds();
        }
    }
}
