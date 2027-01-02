package probe.hooks;

import com.simibubi.create.foundation.blockEntity.SmartBlockEntityTicker;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import probe.TickCounts;

@Mixin(SmartBlockEntityTicker.class)
abstract class CreateTickCheck {
    @Inject(method = "tick", at = @At("HEAD"), remap = false)
    private void countActualCalls(Level level, BlockPos pos, BlockState state, BlockEntity entity, CallbackInfo ci) {
        ((TickCounts) level).tickProbe$visit();
    }
}
