package clock.mixin;

import clock.ClockProbe;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets="cn.disy920.dimparallel_factory.core.DimensionSelection", remap=false)
abstract class IndependentMixin {
    @Inject(method="secondary", at=@At("RETURN"), cancellable=true)
    private static void clock$split(CallbackInfoReturnable<List<ServerLevel>> ci) {
        ci.setReturnValue(ClockProbe.split(ci.getReturnValue()));
    }
}
