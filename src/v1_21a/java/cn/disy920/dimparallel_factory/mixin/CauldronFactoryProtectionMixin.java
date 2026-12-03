package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LayeredCauldronBlock.class)
public abstract class CauldronFactoryProtectionMixin {
    @Inject(method = "handleEntityOnFireInside", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$protectCauldron(BlockState state, Level level, BlockPos pos, CallbackInfo ci) {
        if (!FactoryProtection.permitsEnvironment(level, "consumptively_extinguish")) {
            ci.cancel();
        }
    }
}
