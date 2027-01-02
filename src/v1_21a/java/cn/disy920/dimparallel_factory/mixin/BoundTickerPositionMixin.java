package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.TickerPositions;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 缓存跟随单次绑定。外层包装器仍可随时换绑、休眠或移除。 */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity", priority = 900)
abstract class BoundTickerPositionMixin {
    @Shadow @Final private BlockEntity blockEntity;
    @Unique private @Nullable BlockPos dimparallel_factory$fixedPosition;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void dimparallel_factory$bind(CallbackInfo ci) {
        dimparallel_factory$fixedPosition = TickerPositions.forBinding(blockEntity);
    }

    @Unique
    public final @Nullable BlockEntity dimparallel_factory$directMachine() {
        return dimparallel_factory$fixedPosition != null ? blockEntity : null;
    }

    // Optional optimization: let a higher-priority replacement win. Cache misses
    // call the original virtual getter directly, without an Operation/varargs bridge.
    @Redirect(method = "getPos", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/entity/BlockEntity;getBlockPos()Lnet/minecraft/core/BlockPos;"),
        require = 0)
    private BlockPos dimparallel_factory$position(BlockEntity entity) {
        BlockPos cached = dimparallel_factory$fixedPosition;
        return cached != null ? cached : entity.getBlockPos();
    }
}
