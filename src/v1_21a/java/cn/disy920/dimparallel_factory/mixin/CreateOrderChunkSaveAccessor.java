package cn.disy920.dimparallel_factory.mixin;

import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ChunkMap.class)
public interface CreateOrderChunkSaveAccessor {
    @Invoker("getChunks")
    Iterable<net.minecraft.server.level.ChunkHolder> dimparallel_factory$orderChunks();

    @Invoker("save")
    boolean dimparallel_factory$saveOrderChunk(ChunkAccess chunk);
}
