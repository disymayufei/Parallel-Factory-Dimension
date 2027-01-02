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
@Mixin(targets = "com.enxv.aeronauticsstructuretool.blueprint.placement.NativeBlueprintPlacementService", remap = false)
public abstract class PublicFactoryToolMixin {
    @Inject(method = "place", at = @At("HEAD"))
    private static void dimparallel_factory$rejectTool(CallbackInfoReturnable<Object> result,
            @Local(argsOnly = true) ServerLevel level) throws java.io.IOException {
        if (PublicFactory.blocksPhysics(level)) {
            throw new java.io.IOException(PublicFactory.physicsMessage(level));
        }
    }
}
