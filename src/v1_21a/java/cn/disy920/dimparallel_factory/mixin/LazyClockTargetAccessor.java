package cn.disy920.dimparallel_factory.mixin;

import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "net.pinkcats.createlazytick.Channel.ClockSyncPacket$RequestTarget", remap = false)
public interface LazyClockTargetAccessor {
    @Accessor("pos")
    BlockPos dimparallel_factory$clockPosition();
}
