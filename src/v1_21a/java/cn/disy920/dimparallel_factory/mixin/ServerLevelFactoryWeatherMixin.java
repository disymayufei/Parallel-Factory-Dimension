package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;

import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
public abstract class ServerLevelFactoryWeatherMixin {
    @Inject(method = "advanceWeatherCycle", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$clearFactoryWeather(CallbackInfo ci) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled() && level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator) {
            level.setRainLevel(0.0F);
            level.setThunderLevel(0.0F);
            ci.cancel();
        }
    }
}
