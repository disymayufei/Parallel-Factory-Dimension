package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.Optional;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.verr1.synaxis.foundation.physics.sable.SableAssemblyAccess", remap = false)
abstract class FactorySynaxisAssemblyMixin {
    @Inject(method = "assemble", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$guardSynaxis(CallbackInfoReturnable<Optional<?>> result,
            @Local(argsOnly = true) ServerLevel level) {
        if (PublicFactory.blocksPhysics(level)) {
            result.setReturnValue(Optional.empty());
        }
    }
}
