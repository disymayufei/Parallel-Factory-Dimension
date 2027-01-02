package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "dev.rew1nd.sableschematicapi.survival.SableBlueprintIncrementalPlacer", remap = false)
public abstract class PublicFactoryConstructionMixin {
    @Inject(method = "requireContainer", at = @At("HEAD"))
    private static void dimparallel_factory$rejectConstruction(CallbackInfoReturnable<Object> result,
            @Local(argsOnly = true) ServerLevel level) {
        if (PublicFactory.blocksPhysics(level)) {
            throw new IllegalStateException(PublicFactory.physicsMessage(level));
        }
    }
}
