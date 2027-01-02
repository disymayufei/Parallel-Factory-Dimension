package cn.disy920.dimparallel_factory.core;

import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import cn.disy920.dimparallel_factory.factory.FactoryLevelData;
import cn.disy920.dimparallel_factory.mixin.CreateOrderChunkSaveAccessor;
import com.mojang.logging.LogUtils;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.IOWorker;
import org.slf4j.Logger;

/**
 * 提前提交本轮强制保存可立即写出的区块。区块快照、POI 和模组回调仍在服务器线程执行。
 * 不动 holder 的可访问标记，原版随后照常复查变脏的区块、处理卸载、刷盘并发布保存事件。
 */
public final class FullSaveBatch implements AutoCloseable {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ThreadLocal<FullSaveBatch> CURRENT = new ThreadLocal<>();
    private static final int BURST = 64;
    private static final int MAX_EARLY_WRITES = 4096;
    private final List<Write> writes = new ArrayList<>();
    private final long started = System.nanoTime();
    private LevelChunk submitting;
    private boolean success = true;

    private record Queue(ServerLevel level, CreateOrderChunkSaveAccessor map, Iterator<ChunkHolder> chunks) {}
    private record Write(LevelChunk chunk, CompletableFuture<Void> result) {}

    public FullSaveBatch() {
        CURRENT.set(this);
    }

    public static boolean active() {
        return CURRENT.get() != null;
    }

    /** 在原版 exceptionally 消化异常前保留原始 future，防止较早失败的写入被当作成功。 */
    public static void track(ChunkAccess chunk, CompletableFuture<Void> result) {
        var batch = CURRENT.get();
        if (batch != null && batch.submitting == chunk) {
            batch.writes.add(new Write(batch.submitting, result));
        }
    }

    private static int submitFactoryData(MinecraftServer server) {
        // beforeSave has returned ownership to the server. NeoForge copies dirty SavedData
        // here and queues the file writes on its ordered IO worker. The ordinary level save
        // below still checks for later mutations and waits for that same worker.
        int factories = 0;
        if (DimParallelConfig.overlapFactoryDataWrites) {
            for (var level : server.getAllLevels()) {
                if (level.getLevelData() instanceof FactoryLevelData && !level.noSave()
                        && server.getLevel(level.dimension()) == level && !IndependentFactories.busy(level)) {
                    level.getChunkSource().getDataStorage().save();
                    factories++;
                }
            }
        }
        return factories;
    }

    public void submit(MinecraftServer server) {
        var queues = new ArrayDeque<Queue>();
        for (var level : server.getAllLevels()) {
            var map = level.getChunkSource().chunkMap;
            if (map.chunkScanner() instanceof IOWorker) {
                var access = (CreateOrderChunkSaveAccessor)map;
                queues.add(new Queue(level, access, access.dimparallel_factory$orderChunks().iterator()));
            }
        }
        int levels = queues.size();
        if (levels < 2) {
            return;
        }
        // 轮流给每个维度的 IOWorker 供给数据，避免主世界一次占满预提交额度。
        while (!queues.isEmpty() && writes.size() < MAX_EARLY_WRITES) {
            Queue queue = queues.removeFirst();
            if (server.getLevel(queue.level.dimension()) != queue.level) {
                continue;
            }
            int until = Math.min(writes.size() + BURST, MAX_EARLY_WRITES);
            while (writes.size() < until && queue.chunks.hasNext()) {
                var holder = queue.chunks.next();
                if (!holder.wasAccessibleSinceLastSave() || !holder.isReadyForSaving()
                    || !(holder.getLatestChunk() instanceof LevelChunk chunk) || !chunk.isUnsaved()
                    || chunk.getLevel() != queue.level) {
                    continue;
                }
                var pos = chunk.getPos();
                if (queue.level.getChunkSource().getChunkNow(pos.x, pos.z) != chunk) {
                    continue;
                }
                int before = writes.size();
                submitting = chunk;
                try {
                    if (!queue.map.dimparallel_factory$saveOrderChunk(chunk) || writes.size() == before) {
                        // 存储实现被替换或同步序列化失败，交还原版完整保存路径。
                        chunk.setUnsaved(true);
                        LOGGER.warn("[factory-flush] Falling back to normal save at {} {}", queue.level.dimension().location(), pos);
                        return;
                    }
                } finally {
                    submitting = null;
                }
            }
            if (queue.chunks.hasNext()) {
                queues.addLast(queue);
            }
        }
        // Give the chunk writers a head start before submitting small metadata files.
        long chunkMillis = elapsedMillis();
        int factories = submitFactoryData(server);
        long prepared = elapsedMillis();
        LOGGER.info("[factory-flush] queued={} levels={} prepareMs={} factories={} dataMs={}",
            writes.size(), levels, prepared, factories, prepared - chunkMillis);
    }

    public boolean succeeded() {
        return success;
    }

    private long elapsedMillis() {
        return (System.nanoTime() - started) / 1_000_000L;
    }

    @Override
    public void close() {
        try {
            // 正常返回时原版 flush 已等待了这些写入。异常退出时也要收回已提交的结果。
            for (var write : writes) {
                try {
                    write.result.join();
                } catch (CompletionException | CancellationException failure) {
                    write.chunk.setUnsaved(true);
                    if (success) {
                        LOGGER.error("[factory-flush] Write failed at {} {}", write.chunk.getLevel().dimension().location(),
                            write.chunk.getPos(), failure);
                    }
                    success = false;
                }
            }
            LOGGER.info("[factory-flush] queued={} writesOk={} totalMs={}", writes.size(), success, elapsedMillis());
        } finally {
            CURRENT.remove();
        }
    }
}
