package cn.disy920.dimparallel_factory.core;

import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

/** Access the published full chunk without scheduling work on the world or server thread. */
public interface LoadedChunkAccess {
    @Nullable LevelChunk dimparallel_factory$loadedChunk(int x, int z);
}
