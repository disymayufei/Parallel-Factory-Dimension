package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.BlockEntityProfile;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.List;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Level.class)
abstract class BlockEntityProfileMixin {
    @Shadow @Final protected List<TickingBlockEntity> blockEntityTickers;
    @Unique private @Nullable BlockEntityProfile dimparallel_factory$profile;

    @Inject(method = "tickBlockEntities", at = @At("HEAD"))
    private void dimparallel_factory$startSample(CallbackInfo ci) {
        dimparallel_factory$profile = BlockEntityProfile.begin((Level)(Object)this);
    }

    @WrapOperation(method = "tickBlockEntities", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/entity/TickingBlockEntity;tick()V"))
    private void dimparallel_factory$timeMachine(TickingBlockEntity ticker, Operation<Void> tick) {
        var profile = dimparallel_factory$profile;
        if (profile == null) {
            tick.call(ticker);
            return;
        }
        profile.measure(ticker, tick);
    }

    @Inject(method = "tickBlockEntities", at = @At("RETURN"))
    private void dimparallel_factory$endSample(CallbackInfo ci) {
        var profile = dimparallel_factory$profile;
        if (profile != null) {
            dimparallel_factory$profile = null;
            profile.countBindings(blockEntityTickers);
        }
    }
}
