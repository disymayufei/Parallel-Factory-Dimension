package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

// Block edits and assembly can run outside ServerSubLevelContainer.tick. Each scratch object
// belongs to one invocation, including when a wheel or block callback re-enters on this thread.
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.physics.mass.MassTracker", remap = false)
abstract class SableInertiaMixin {
    @ModifyExpressionValue(method = "addBlockInertia", at = @At(value = "FIELD",
        target = "Ldev/ryanhcode/sable/api/physics/mass/MassTracker;BLOCK_INERTIA:Lorg/joml/Matrix3d;"))
    private static Matrix3d dimparallel_factory$inertia(Matrix3d unused, @Share("inertia") LocalRef<Matrix3d> local) {
        if (local.get() == null) {
            local.set(new Matrix3d());
        }
        return local.get();
    }
}

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.physics.floating_block.FloatingBlockData", remap = false)
abstract class SableFloatingBlockMixin {
    @ModifyExpressionValue(method = "addData", at = @At(value = "FIELD",
        target = "Ldev/ryanhcode/sable/physics/floating_block/FloatingBlockData;tempMassMatrix:Lorg/joml/Matrix3d;"))
    private Matrix3d dimparallel_factory$mass(Matrix3d unused) {
        return new Matrix3d();
    }

    @ModifyExpressionValue(method = {"addData", "computePressureScale"}, at = {
        @At(value = "FIELD", target = "Ldev/ryanhcode/sable/physics/floating_block/FloatingBlockData;tempPosOffset:Lorg/joml/Vector3d;"),
        @At(value = "FIELD", target = "Ldev/ryanhcode/sable/physics/floating_block/FloatingBlockData;positionTemp:Lorg/joml/Vector3d;")
    })
    private Vector3d dimparallel_factory$position(Vector3d unused, @Share("position") LocalRef<Vector3d> local) {
        if (local.get() == null) {
            local.set(new Vector3d());
        }
        return local.get();
    }
}

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.physics.ReactionWheelManager", remap = false)
abstract class SableReactionWheelMixin {
    @ModifyExpressionValue(method = {"physicsTick", "wheelChanged"}, at = @At(value = "FIELD",
        target = "Ldev/ryanhcode/sable/physics/ReactionWheelManager;totalLocalAngularMomentum:Lorg/joml/Vector3d;"))
    private Vector3d dimparallel_factory$momentum(Vector3d unused, @Share("momentum") LocalRef<Vector3d> local) {
        if (local.get() == null) {
            local.set(new Vector3d());
        }
        return local.get();
    }

    @ModifyExpressionValue(method = {"physicsTick", "addWheelMomentumToLocalVector"}, at = @At(value = "FIELD",
        target = "Ldev/ryanhcode/sable/physics/ReactionWheelManager;temp:Lorg/joml/Vector3d;"))
    private Vector3d dimparallel_factory$wheel(Vector3d unused, @Share("wheel") LocalRef<Vector3d> local) {
        if (local.get() == null) {
            local.set(new Vector3d());
        }
        return local.get();
    }
}

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.util.SableMathUtils", remap = false)
abstract class SableMathMixin {
    @ModifyExpressionValue(method = "multiplyInnerProduct", at = @At(value = "FIELD",
        target = "Ldev/ryanhcode/sable/util/SableMathUtils;temp:Lorg/joml/Vector3d;"))
    private static Vector3d dimparallel_factory$product(Vector3d unused, @Share("product") LocalRef<Vector3d> local) {
        if (local.get() == null) {
            local.set(new Vector3d());
        }
        return local.get();
    }

    @ModifyExpressionValue(method = "getAngularVelocity", at = @At(value = "FIELD",
        target = "Ldev/ryanhcode/sable/util/SableMathUtils;difference:Lorg/joml/Quaterniond;"))
    private static Quaterniond dimparallel_factory$difference(Quaterniond unused, @Share("difference") LocalRef<Quaterniond> local) {
        if (local.get() == null) {
            local.set(new Quaterniond());
        }
        return local.get();
    }
}
