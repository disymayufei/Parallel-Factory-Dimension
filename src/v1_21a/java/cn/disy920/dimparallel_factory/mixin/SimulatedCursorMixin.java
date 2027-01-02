package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.core.BlockPos.MutableBlockPos;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.navigation_targets.lodestone_compass_compatability.LodestoneTrackingMap", remap = false)
abstract class SimulatedCursorMixin {
    @ModifyExpressionValue(method = "addOrGetLodestoneTrackingPoint", require = 1, at = @At(value = "FIELD",
        target = "Ldev/simulated_team/simulated/content/navigation_targets/lodestone_compass_compatability/LodestoneTrackingMap;DUMMY:Lorg/joml/Vector3d;"))
    private Vector3d dimparallel_factory$distance(Vector3d original, @Share("distance") LocalRef<Vector3d> distance) {
        if (distance.get() == null) {
            distance.set(new Vector3d());
        }
        return distance.get();
    }

    @ModifyExpressionValue(method = "checkLoadedLodestonePositions", require = 0, at = @At(value = "FIELD",
        target = "Ldev/simulated_team/simulated/content/navigation_targets/lodestone_compass_compatability/LodestoneTrackingMap;DUMMY_POS:Lnet/minecraft/core/BlockPos$MutableBlockPos;"))
    private MutableBlockPos dimparallel_factory$cursor(MutableBlockPos original, @Share("cursor") LocalRef<MutableBlockPos> cursor) {
        if (!DimensionTickCoordinator.isParallelThread()) {
            return original;
        }
        if (cursor.get() == null) {
            cursor.set(new MutableBlockPos());
        }
        return cursor.get();
    }
}
