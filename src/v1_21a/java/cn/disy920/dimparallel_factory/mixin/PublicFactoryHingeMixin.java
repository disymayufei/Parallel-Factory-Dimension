package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.world.level.block.entity.BlockEntity;

@Pseudo
@Mixin(targets = "com.enxv.aerouniversaljoint.content.HydraulicConnectionHeadBlockEntity", remap = false)
public abstract class PublicFactoryHingeMixin {
    @Inject(method = "createHingeLinkSubLevel", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$rejectLink(CallbackInfoReturnable<Object> result) {
        if (PublicFactory.blocksPhysics(((BlockEntity) (Object) this).getLevel())) {
            // The hinge treats a missing link as a failed connection.
            result.setReturnValue(null);
        }
    }
}
