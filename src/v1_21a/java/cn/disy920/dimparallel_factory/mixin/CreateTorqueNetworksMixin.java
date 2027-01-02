package cn.disy920.dimparallel_factory.mixin;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.TorquePropagator", remap = false)
abstract class CreateTorqueNetworksMixin {
    @Shadow static Map<LevelAccessor, ?> networks;

    // Inner networks belong to a single level. Only the directory is shared.
    @Inject(method = "<clinit>", at = @At("TAIL"))
    private static void dimparallel_factory$publishWorlds(CallbackInfo ci) {
        networks = new ConcurrentHashMap<>(networks);
    }
}
