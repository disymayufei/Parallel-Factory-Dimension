package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.world.level.block.entity.BlockEntity;

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.blocks.swivel_bearing.SwivelBearingBlockEntity", remap = false)
public abstract class PublicFactorySwivelMixin {
    @Inject(method = "assemble", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$denySwivel(CallbackInfo ci) {
        if (PublicFactory.blocksPhysics(((BlockEntity) (Object) this).getLevel())) {
            ci.cancel();
        }
    }
}
