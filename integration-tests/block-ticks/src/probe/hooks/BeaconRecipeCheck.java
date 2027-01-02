package probe.hooks;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import probe.Lifecycle;

@Mixin(BeaconBlockEntity.class)
abstract class BeaconRecipeCheck {
    @Inject(method = "tick", at = @At("HEAD"))
    private static void checkContext(Level level, BlockPos pos, BlockState state,
            BeaconBlockEntity beacon, CallbackInfo ci) {
        Lifecycle.observeRecipe(level, beacon);
    }
}
