package probe.mixin;

import cn.disy920.dimparallel_factory.core.SableStepChanges;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "dev.ryanhcode.sable.physics.callback.FragileBlockCallback", remap = false)
abstract class FragileHit {
    @Inject(method = "sable$onCollision", at = @At("HEAD"))
    private void simulateNativeHelper(CallbackInfoReturnable<?> ci) {
        probe.CallbackProbe.exercise();
    }

    @Inject(method = "onHit", at = @At("HEAD"))
    private void hit(ServerLevel level, BlockPos pos, BlockState state, Vector3d velocity, CallbackInfoReturnable<?> ci) {
        probe.CallbackProbe.effect(level, pos);
    }
}

@Mixin(targets = {"dev.ryanhcode.sable.physics.callback.BellBlockCallback",
    "dev.ryanhcode.sable.neoforge.physics.callback.AbstractBellBlockCallback",
    "dev.ryanhcode.sable.physics.callback.BeehiveBlockCallback",
    "dev.ryanhcode.sable.physics.callback.ExplosiveBlockCallback"}, remap = false)
abstract class OtherHit {
    @Inject(method = "onHit", at = @At("HEAD"))
    private void hit(ServerLevel level, BlockPos pos, BlockState state, Vector3d velocity, CallbackInfoReturnable<?> ci) {
        probe.CallbackProbe.effect(level, pos);
    }
}

@Mixin(targets = "dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline", remap = false)
abstract class RapierEdit {
    @Shadow @Final private ServerLevel level;

    @Inject(method = "handleBlockChange", at = @At("HEAD"))
    private void enter(CallbackInfo ci) {
        if (SableStepChanges.isStepping(level)) { throw new AssertionError("voxel update reentered the stepping world"); }
        probe.RapierProbe.physicsEdits.incrementAndGet();
    }
}
