package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.LevelBatches;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.Collection;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.ryanhcode.offroad.content.blocks.wheel_mount.WheelMountBlockEntity", remap = false)
abstract class OffroadForcesMixin {
    private static final String QUEUE = "Ldev/ryanhcode/offroad/content/blocks/wheel_mount/WheelMountBlockEntity;queuedWheelMounts:Ljava/util/Collection;";

    @ModifyExpressionValue(method = "sable$physicsTick", require = 1, at = @At(value = "FIELD", target = QUEUE))
    private Collection<?> dimparallel_factory$queue(Collection<?> original) {
        if (DimensionTickCoordinator.isEnabled() && ((BlockEntity) (Object) this).getLevel() instanceof LevelBatches.Owner owner) {
            return owner.dimparallel_factory$batches().wheels;
        }
        return original;
    }

    @ModifyExpressionValue(method = "applyAllBatchedForces", require = 2, at = @At(value = "FIELD", target = QUEUE))
    private static Collection<?> dimparallel_factory$apply(Collection<?> original, @Local(argsOnly = true) ServerLevel level) {
        if (DimensionTickCoordinator.isEnabled() && level instanceof LevelBatches.Owner owner) {
            return owner.dimparallel_factory$batches().wheels;
        }
        return original;
    }
}
