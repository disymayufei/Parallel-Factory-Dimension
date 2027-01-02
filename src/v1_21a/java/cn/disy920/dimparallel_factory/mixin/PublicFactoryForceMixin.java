package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.server.level.ServerLevel;

@Mixin(ServerLevel.class)
public abstract class PublicFactoryForceMixin {
    @Inject(method = "setChunkForced", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$denyForce(int x, int z, boolean add, CallbackInfoReturnable<Boolean> result) {
        if (add && PublicFactory.isPublic((ServerLevel) (Object) this)) {
            result.setReturnValue(false);
        }
    }
}
