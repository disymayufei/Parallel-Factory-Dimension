package probe.mixin;

import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import probe.StepIsolationProbe;

@Mixin(value = SubLevelPhysicsSystem.class, remap = false)
abstract class MassUpdateProbeMixin {
    @Inject(method = "updateMassDataFromBlockChange", at = @At("HEAD"))
    private void probe$mass(SubLevel subLevel, BlockPos pos, BlockState before, BlockState after,
            boolean immediate, CallbackInfo ci) {
        StepIsolationProbe.recordMass(((SubLevelPhysicsSystem)(Object)this).getLevel(), pos, immediate);
    }
}
