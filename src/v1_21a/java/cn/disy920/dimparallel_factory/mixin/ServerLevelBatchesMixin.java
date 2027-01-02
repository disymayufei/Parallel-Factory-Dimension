package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.LevelBatches;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ServerLevel.class)
abstract class ServerLevelBatchesMixin implements LevelBatches.Owner {
    @Unique private final LevelBatches dimparallel_factory$pending = new LevelBatches();

    @Override
    public LevelBatches dimparallel_factory$batches() {
        return dimparallel_factory$pending;
    }
}
