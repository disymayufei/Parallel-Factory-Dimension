package cn.disy920.dimparallel_factory.core;

import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

/** Only attached to a ticker whose isRemoved() delegates directly to this entity. */
public interface BoundMachine {
    @Nullable BlockEntity dimparallel_factory$directMachine();
}
