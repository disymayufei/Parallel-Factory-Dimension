package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DropCaptureMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.deployer.DeployerHandler", remap = false)
abstract class CreateDeployerDropsMixin {
    @Shadow @Final @Mutable private static Map<BlockPos, List<ItemEntity>> CAPTURED_BLOCK_DROPS;
    @Shadow @Final @Mutable public static Map<BlockPos, List<ItemEntity>> CAPTURED_BLOCK_DROPS_VIEW;

    @Inject(method = "<clinit>", at = @At("TAIL"))
    private static void dimparallel_factory$isolateCaptures(CallbackInfo ci) {
        CAPTURED_BLOCK_DROPS = new DropCaptureMap<>();
        CAPTURED_BLOCK_DROPS_VIEW = Collections.unmodifiableMap(CAPTURED_BLOCK_DROPS);
    }
}
