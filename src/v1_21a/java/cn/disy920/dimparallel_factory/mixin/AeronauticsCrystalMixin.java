package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.LevelBatches;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import java.util.List;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.eriksonn.aeronautics.api.levitite_blend_crystallization.LevititeCrystallizerManager", remap = false)
abstract class AeronauticsCrystalMixin {
    private static final String QUEUE = "Ldev/eriksonn/aeronautics/api/levitite_blend_crystallization/LevititeCrystallizerManager;queuedTickers:Ljava/util/List;";

    @ModifyExpressionValue(method = "addTicker", require = 1, at = @At(value = "FIELD", target = QUEUE))
    private static List<?> dimparallel_factory$enqueue(List<?> original, @Local(argsOnly = true) Level level) {
        if (DimensionTickCoordinator.isEnabled() && level instanceof LevelBatches.Owner owner) {
            return owner.dimparallel_factory$batches().pending();
        }
        return original;
    }

    @ModifyExpressionValue(method = "addQueued", require = 2, at = @At(value = "FIELD", target = QUEUE))
    private static List<?> dimparallel_factory$drain(List<?> original, @Local(argsOnly = true) Level level,
            @Share("batch") LocalRef<List<?>> batch) {
        if (DimensionTickCoordinator.isEnabled() && level instanceof LevelBatches.Owner owner) {
            if (batch.get() == null) {
                batch.set(owner.dimparallel_factory$batches().takePending());
            }
            return batch.get();
        }
        return original;
    }
}
