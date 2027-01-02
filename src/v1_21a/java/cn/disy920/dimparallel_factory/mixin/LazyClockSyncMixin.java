package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.LazyClockRequests;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.pinkcats.createlazytick.helper.NetworkSyncHelper", remap = false)
abstract class LazyClockSyncMixin {
    // The five-argument overload delegates to this one. Only a successful
    // dequeue has side effects, so avoid even formatting the dimension on a miss.
    @Inject(method = "createLazyTick$syncPacketData(Lnet/pinkcats/createlazytick/bridge/Create/ISmartBlockEntityControl;"
        + "Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;IILnet/minecraft/world/level/block/entity/BlockEntity;)V",
        at = @At("HEAD"), cancellable = true, require = 1)
    private static void dimparallel_factory$skipEmptyClockLookup(@Coerce Object control, Level level,
            BlockPos pos, int delay, int tier, BlockEntity machine, CallbackInfo ci) {
        if (pos != null && !LazyClockRequests.mayHaveRequest(pos)) {
            ci.cancel();
        }
    }
}
