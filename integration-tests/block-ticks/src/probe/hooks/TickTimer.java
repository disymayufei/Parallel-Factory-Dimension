package probe.hooks;

import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import probe.TickBench;
import probe.TickCounts;

@Mixin(Level.class)
abstract class TickTimer implements TickCounts {
    @Unique private int tickProbe$calls;

    @Override
    public void tickProbe$visit() {
        tickProbe$calls++;
    }

    @Inject(method = "tickBlockEntities", at = @At("HEAD"))
    private void benchStart(CallbackInfo ci) {
        tickProbe$calls = 0;
        TickBench.start((Level) (Object) this);
    }

    @Inject(method = "tickBlockEntities", at = @At("RETURN"))
    private void benchFinish(CallbackInfo ci) {
        TickBench.finish((Level) (Object) this, tickProbe$calls);
    }
}
