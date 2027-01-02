package cn.disy920.dimparallel_factory.logistics;

import cn.disy920.dimparallel_factory.mixin.CreateOrderChunkSaveAccessor;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import com.simibubi.create.content.logistics.packagerLink.LogisticsNetworkSavedData;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.IOWorker;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.IOUtilities;

/** One group of shipments. Chunk serialization stays on the world thread; I/O never waits there. */
final class OrderCheckpoint {
    private record Scan(ServerLevel level, Iterator<ChunkHolder> holders) {}
    private record ChunkRef(ServerLevel level, ChunkPos pos) {}
    private final ArrayDeque<ChunkRef> witnesses = new ArrayDeque<>();
    private ChunkHolder waiting;
    private int retries;
    private final ArrayList<java.util.function.Consumer<String>> failures = new ArrayList<>();
    private final ArrayDeque<Scan> scans = new ArrayDeque<>();
    private final Set<IOWorker> stores = new HashSet<>();
    private final ArrayList<CompletableFuture<Void>> writes = new ArrayList<>();
    private CompletableFuture<Void> barrier;
    private final ArrayList<Runnable> completions = new ArrayList<>();

    void onFlush(Runnable success, java.util.function.Consumer<String> uncertain) {
        completions.add(success);
        failures.add(uncertain);
    }

    private void uncertain(String reason) { failures.forEach(callback -> callback.accept(reason)); }

    private void include(ServerLevel level) {
        if (!(level.getChunkSource().chunkMap.chunkScanner() instanceof IOWorker worker)) {
            throw new IllegalStateException("Chunk storage does not expose an asynchronous save barrier");
        }
        stores.add(worker);
    }

    void addWitness(ServerLevel level, ChunkPos pos) {
        include(level);
        witnesses.add(new ChunkRef(level, pos));
    }

    private static void save(ServerLevel level, LevelChunk chunk) {
        if (chunk.isUnsaved() && !((CreateOrderChunkSaveAccessor)level.getChunkSource().chunkMap)
                .dimparallel_factory$saveOrderChunk(chunk)) {
            throw new IllegalStateException("Failed to queue order chunk " + chunk.getPos());
        }
    }

    void includeOtherDirtyChunks(ServerLevel level) {
        include(level);
        var map = (CreateOrderChunkSaveAccessor)level.getChunkSource().chunkMap;
        scans.add(new Scan(level, map.dimparallel_factory$orderChunks().iterator()));
    }

    void includePromises(CompletableFuture<Void> saved) { writes.add(saved); }

    static CompletableFuture<Void> savePromises(MinecraftServer server) {
        // Use the same FIFO as vanilla saves of this file. Other SavedData (e.g. trains) is unrelated.
        var data = LogisticsNetworkSavedData.load(server);
        if (data.isDirty()) {
            var tag = new CompoundTag();
            tag.put("data", data.save(new CompoundTag(), server.registryAccess()).copy());
            NbtUtils.addCurrentDataVersion(tag);
            var path = server.getWorldPath(LevelResource.ROOT).resolve("data/create_logistics.dat");
            var written = new CompletableFuture<Void>();
            IOUtilities.withIOWorker(() -> {
                try {
                    IOUtilities.writeNbtCompressed(tag, path);
                    written.complete(null);
                } catch (Exception e) { written.completeExceptionally(e); }
            });
            data.setDirty(false);
            return written;
        } else {
            var prior = new CompletableFuture<Void>();
            IOUtilities.withIOWorker(() -> prior.complete(null));
            return prior;
        }
    }

    boolean waitingForWorld() {
        if (!witnesses.isEmpty()) {
            return IndependentFactories.deferWhileBusy(witnesses.element().level);
        }
        return !scans.isEmpty() && IndependentFactories.deferWhileBusy(scans.element().level);
    }

    boolean advance() {
        // Vanilla publishes a new visible holder map when the set of chunks changes.
        // Iterate the published view incrementally; never wait for chunk generation or serialization readiness.
        if (!witnesses.isEmpty()) {
            var ref = witnesses.remove();
            var chunk = ref.level.getChunkSource().getChunkNow(ref.pos.x, ref.pos.z);
            if (chunk == null) {
                uncertain("订单涉及的区块已卸载 " + ref.level.dimension().location() + " " + ref.pos);
                return true;
            }
            save(ref.level, chunk);
            if (!witnesses.isEmpty() || !scans.isEmpty()) { return false; }
        }
        for (int i = 0; i < 64 && !scans.isEmpty(); i++) {
            var scan = scans.element();
            if (IndependentFactories.deferWhileBusy(scan.level)) {
                return false;
            }
            if (waiting == null && !scan.holders.hasNext()) { scans.remove(); continue; }
            var holder = waiting != null ? waiting : scan.holders.next();
            waiting = null;
            var latest = holder.getLatestChunk();
            if (latest instanceof net.minecraft.world.level.chunk.ImposterProtoChunk imposter) {
                latest = imposter.getWrapped();
            }
            if (!(latest instanceof LevelChunk chunk) || !chunk.isUnsaved()) { continue; }
            if (!holder.isReadyForSaving()) {
                if (++retries > 200) {
                    uncertain("扫描未知容器时区块超过 200 tick 未就绪 " + scan.level.dimension().location() + " " + chunk.getPos());
                    return true;
                }
                waiting = holder;
                return false;
            }
            retries = 0;
            if (scan.level.getChunkSource().getChunkNow(chunk.getPos().x, chunk.getPos().z) != chunk) {
                uncertain("扫描未知容器时区块已卸载或更换 " + scan.level.dimension().location() + " " + chunk.getPos());
                return true;
            }
            save(scan.level, chunk);
            return false;
        }
        if (!scans.isEmpty()) { return false; }
        if (barrier == null) {
            for (var store : stores) { writes.add(store.synchronize(true)); }
            barrier = CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new));
        }
        if (!barrier.isDone()) { return false; }
        barrier.getNow(null);
        completions.forEach(Runnable::run);
        return true;
    }

    boolean awaitingFlush() { return barrier != null; }
}
