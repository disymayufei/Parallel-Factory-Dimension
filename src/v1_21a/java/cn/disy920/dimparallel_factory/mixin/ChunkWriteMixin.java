package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.FullSaveBatch;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ChunkMap.class, priority = 1500)
abstract class ChunkWriteMixin {
    @ModifyExpressionValue(method = "save", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ChunkMap;write(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/nbt/CompoundTag;)Ljava/util/concurrent/CompletableFuture;"),
        require = 0)
    private CompletableFuture<Void> dimparallel_factory$trackWrite(CompletableFuture<Void> result,
            @Local(argsOnly = true) ChunkAccess chunk) {
        FullSaveBatch.track(chunk, result);
        return result;
    }

    // ByePregen 可在 save 入口直接提交原始字节，跳过 ChunkMap.write。
    @ModifyExpressionValue(method = "byepregen$writeRawChunk", remap = false, require = 0,
        at = @At(value = "INVOKE", target = "Lcom/moepus/byepregen/chunksave/storage/RawChunkStorage;"
            + "byepregen$writeRawChunkData(Lnet/minecraft/world/level/ChunkPos;"
            + "Lcom/moepus/byepregen/chunksave/storage/RawChunkData;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Void> dimparallel_factory$trackRawWrite(CompletableFuture<Void> result,
            @Local(argsOnly = true) ChunkAccess chunk) {
        FullSaveBatch.track(chunk, result);
        return result;
    }
}
