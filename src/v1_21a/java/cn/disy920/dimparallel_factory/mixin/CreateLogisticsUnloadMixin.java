package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.CreateLogisticsEndpoint;
import cn.disy920.dimparallel_factory.core.CreateLogisticsRoutes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour", remap = false)
abstract class CreateLogisticsUnloadMixin {
    @Inject(method = {"unload", "destroy"}, at = @At("HEAD"))
    private void dimparallel_factory$removeEndpoint(CallbackInfo ci) {
        if (this instanceof CreateLogisticsEndpoint) {
            CreateLogisticsRoutes.LOADED.remove(this);
        }
    }
}
