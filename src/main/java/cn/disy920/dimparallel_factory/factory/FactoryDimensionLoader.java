package cn.disy920.dimparallel_factory.factory;

import cn.disy920.dimparallel_factory.factory.console.CreativeConsoleSnapshot;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.mixin.MinecraftServerDimensionsAccessor;

import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import cn.disy920.dimparallel_factory.mixin.SaveQueueAccessor;
import java.util.UUID;
import java.util.List;
import java.util.Optional;
import java.util.HashSet;
import java.util.Set;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ForcedChunksSavedData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

/** 管理工厂的按需加载、名额统计，以及空闲时的安全卸载。 */
@SuppressWarnings("deprecation") // NeoForge 通过 markWorldsDirty 标记维度数组缓存失效。
public final class FactoryDimensionLoader {
    private static final ResourceKey<DimensionType> TYPE = ResourceKey.create(
        Registries.DIMENSION_TYPE, ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "factory"));
    private static final ChunkProgressListener NO_PROGRESS = new ChunkProgressListener() {
        @Override
        public void updateSpawnPos(ChunkPos pos) {}

        @Override
        public void onStatusChange(ChunkPos pos, @Nullable ChunkStatus status) {}

        @Override
        public void start() {}

        @Override
        public void stop() {}
    };

    private final MinecraftServer server;
    private final FactoryService registry;
    private final FactoryCapacity capacity;
    private final Set<ResourceKey<Level>> dynamicLevels = new HashSet<>();
    private final Set<ResourceKey<Level>> failedLevels = new HashSet<>();
    private record Closing(ServerLevel level, UUID actor) {}
    private record UnloadRequest(UUID actor, boolean creativeAdmin, @Nullable UUID subject) {}
    private final Map<ResourceKey<Level>, UnloadRequest> requests = new HashMap<>();
    private final Map<ResourceKey<Level>, Closing> closing = new HashMap<>();
    private final Map<ResourceKey<Level>, Integer> idleSince = new HashMap<>();
    private final Map<ResourceKey<Level>, Integer> deferredSince = new HashMap<>();
    private final Set<ResourceKey<Level>> retryIdleCheck = new HashSet<>();
    private static final int IDLE_GRACE_TICKS = 600;

    public enum UnloadResult { UNLOADED, BUSY, NOT_MANAGED }

    public FactoryDimensionLoader(MinecraftServer server, FactoryService registry, int limit) {
        this.server = server;
        this.registry = registry;
        this.capacity = new FactoryCapacity(limit);
        requireServerThread();
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator
                    && !capacity.reserve(level.dimension().location().toString())) {
                throw new IllegalStateException("Existing factory dimensions exceed maxLoadedFactories");
            }
        }
    }

    /** 必须在服务器主线程调用。仅当已达加载上限、无法再加载工厂时才返回空值。 */
    public Optional<ServerLevel> load(ResourceKey<Level> key) {
        requireServerThread();
        if (failedLevels.contains(key)) {
            throw new IllegalStateException("Factory is in failed lifecycle state");
        }
        if (closing.containsKey(key)) {
            throw new IllegalStateException("工厂正在卸载，请稍后再进入");
        }
        String id = key.location().toString();
        if (registry.ownerOf(id).isEmpty()) {
            throw new IllegalArgumentException("Factory is not registered");
        }
        ServerLevel existing = server.getLevel(key);
        if (existing != null) {
            IndependentFactories.acquire(existing);
            if (!(existing.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)) {
                throw new IllegalStateException("Dimension ID belongs to a non-factory world");
            }
            if (!capacity.reserve(id)) {
                throw new IllegalStateException("A factory appeared outside the capacity manager");
            }
            return Optional.of(existing);
        }
        if (!capacity.reserve(id)) {
            return Optional.empty();
        }

        var access = (MinecraftServerDimensionsAccessor) server;
        ServerLevel level = null;
        boolean published = false;
        try {
            // MinecraftServer.levels is an ordered mutable map. No worker may iterate it during publication.
            IndependentFactories.quiesce(server);
            var registries = server.registryAccess();
            var biome = registries.registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS);
            var settings = new FlatLevelGeneratorSettings(Optional.of(HolderSet.direct()), biome, List.of());
            settings.getLayersInfo().add(new FlatLayerInfo(1, Blocks.BEDROCK));
            settings.getLayersInfo().add(new FlatLayerInfo(126, Blocks.DIRT));
            settings.getLayersInfo().add(new FlatLayerInfo(1, Blocks.GRASS_BLOCK));
            settings.updateLayers();
            var type = registries.registryOrThrow(Registries.DIMENSION_TYPE).getHolderOrThrow(TYPE);
            var stem = new LevelStem(type, new FactoryChunkGenerator(settings));
            var data = server.getWorldData();
            var localData = new FactoryLevelData(data, server.getTickCount());
            level = new ServerLevel(server, access.dimparallel_factory$executor(), access.dimparallel_factory$storage(),
                localData, key, stem, NO_PROGRESS,
                data.isDebugWorld(), BiomeManager.obfuscateSeed(data.worldGenOptions().seed()),
                List.of(), false, server.overworld().getRandomSequences());
            // 在公布维度、触发加载事件和恢复区块票之前恢复计划刻的时间基准。
            localData.restore(level.getDataStorage());
            if (access.dimparallel_factory$levels().putIfAbsent(key, level) != null) {
                throw new IllegalStateException("Dimension appeared while being loaded");
            }
            published = true;
            server.markWorldsDirty();
            NeoForge.EVENT_BUS.post(new LevelEvent.Load(level));
            // 原版在 MinecraftServer.prepareLevels() 中恢复加载票。按需创建工厂时该方法早已执行，因此须在此恢复原版和 NeoForge 的持久化区块票。
            var forced = level.getDataStorage().get(ForcedChunksSavedData.factory(), "chunks");
            if (forced != null) {
                var chunks = forced.getChunks().iterator();
                while (chunks.hasNext()) level.getChunkSource().updateChunkForced(new ChunkPos(chunks.nextLong()), true);
                net.neoforged.neoforge.common.world.chunk.ForcedChunkManager.reinstatePersistentChunks(level, forced);
            }
            try {
                FactoryChunkPins.restore(level,registry,id);
                registry.suspend(id, false);
            } catch (java.io.IOException error) {
                throw new IllegalStateException("无法保存工厂加载状态", error);
            }
            dynamicLevels.add(key);
            return Optional.of(level);
        } catch (RuntimeException | Error failure) {
            // 回滚期间禁止监听器重入。构造或清理结果不确定时，保留名额直到重启。
            failedLevels.add(key);
            if (level != null) {
                boolean cleanupSucceeded = true;
                if (published) {
                    if (access.dimparallel_factory$levels().remove(key, level)) {
                        server.markWorldsDirty();
                    }
                    try {
                        NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
                    } catch (Throwable unloadFailure) {
                        cleanupSucceeded = false;
                        if (unloadFailure != failure) {
                            failure.addSuppressed(unloadFailure);
                        }
                    }
                }
                try {
                    level.close();
                } catch (Throwable closeFailure) {
                    cleanupSucceeded = false;
                    if (closeFailure != failure) {
                        failure.addSuppressed(closeFailure);
                    }
                }
                if (cleanupSucceeded) {
                    if (server.getLevel(key) == null) {
                        capacity.stopConfirmed(id);
                    }
                    failedLevels.remove(key);
                }
            }
            throw failure;
        }
    }

    public int loadedOrStarting() { return capacity.inUse(); }

    public boolean isClosing(ResourceKey<Level> key) { return requests.containsKey(key) || closing.containsKey(key); }

    public void requestUnload(ResourceKey<Level> key, UUID actor) {
        requestUnload(key, new UnloadRequest(actor, false, null));
    }

    public void requestCreativeUnload(ResourceKey<Level> key, UUID actor) {
        requestCreativeUnload(key, actor, null);
    }

    public void requestCreativeUnload(ResourceKey<Level> key, UUID actor, @Nullable UUID subject) {
        requestUnload(key, new UnloadRequest(actor, true, subject));
    }

    private boolean mayUnload(ResourceKey<Level> key, UnloadRequest request) {
        if (request.creativeAdmin()) {
            return CreativeConsoleSnapshot.canUse(server.getPlayerList().getPlayer(request.actor()))
                && registry.ownerOf(key.location().toString()).isPresent()
                && (request.subject() == null || registry.canManage(key.location().toString(), request.subject()));
        }
        var actor = server.getPlayerList().getPlayer(request.actor());
        return (PublicFactory.ID.equals(key.location().toString()) && actor != null && actor.hasPermissions(2))
            || registry.canManage(key.location().toString(), request.actor());
    }

    private void requestUnload(ResourceKey<Level> key, UnloadRequest request) {
        requireServerThread();
        if (!mayUnload(key, request)) {
            throw new SecurityException("没有管理该工厂的权限");
        }
        if (isClosing(key)) {
            throw new IllegalStateException("该工厂正在卸载");
        }
        if (!dynamicLevels.contains(key)) {
            throw new IllegalStateException("该维度未加载或不由工厂控制台加载");
        }
        if (!server.getLevel(key).players().isEmpty()) {
            throw new IllegalStateException("维度内有玩家，无法卸载");
        }
        requests.put(key, request);
    }

    private void notifyPlayer(UUID id, String text) {
        var player = server.getPlayerList().getPlayer(id);
        if (player != null) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(text));
        }
    }

    /** 仅在服务器刻结束时移出维度。随后分多个刻处理剩余区块任务，期间不运行工厂机器。 */
    private void processRequests() throws java.io.IOException {
        var levels = ((MinecraftServerDimensionsAccessor) server).dimparallel_factory$levels();
        for (var key : Set.copyOf(requests.keySet())) {
            var level = server.getLevel(key);
            if (level != null && IndependentFactories.pendingUnloadWork(level)) {
                continue;
            }
            var request = requests.remove(key);
            var actor = request.actor();
            if (level == null || !mayUnload(key, request) || !level.players().isEmpty()) {
                notifyPlayer(actor, "卸载已取消：请检查管理权限和维度内玩家。");
                continue;
            }
            try {
                IndependentFactories.beforeSave(server);
                if (!level.players().isEmpty() || !mayUnload(key, request)) {
                    notifyPlayer(actor, "卸载已取消：请检查管理权限和维度内玩家。");
                    continue;
                }
                level.save(null, true, false);
                if (!level.players().isEmpty()) { notifyPlayer(actor, "维度内有玩家，已取消卸载。"); continue; }
                registry.suspend(key.location().toString(), true);
            } catch (java.io.IOException | RuntimeException e) {
                notifyPlayer(actor, "工厂存盘失败，已取消卸载。");
                throw e;
            }
            closing.put(key, new Closing(level, actor));
            levels.remove(key, level);
            server.markWorldsDirty();
            dynamicLevels.remove(key);
            idleSince.remove(key);
            deferredSince.remove(key);
            retryIdleCheck.remove(key);
        }
        for (var key : Set.copyOf(closing.keySet())) {
            var state = closing.get(key);
            var level = state.level();
            var chunks = level.getChunkSource();
            chunks.removeTicketsOnClosing(); // 仅移除运行时加载票。区块加载器的持久化记录仍保存在磁盘上。
            chunks.tick(() -> true, false);
            long limit = System.nanoTime() + 2_000_000;
            while (System.nanoTime() < limit && chunks.pollTask()) { }
            if (chunks.chunkMap.hasWork()) {
                continue;
            }
            level.save(null, true, false);
            try {
                NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
                level.close();
            } catch (java.io.IOException | RuntimeException | Error e) {
                failedLevels.add(key);
                server.halt(false);
                throw e;
            }
            closing.remove(key);
            capacity.stopConfirmed(key.location().toString());
            notifyPlayer(state.actor(), "工厂已卸载，加载名额已释放。");
        }
    }

    /** 停服时，仍在等待区块 I/O 的维度也须交给原版流程排空待处理任务。 */
    public void restoreClosingForStop() {
        var levels = ((MinecraftServerDimensionsAccessor) server).dimparallel_factory$levels();
        closing.forEach((key, state) -> {
            if (!failedLevels.contains(key)) {
                levels.putIfAbsent(key, state.level());
            }
        });
        if (!closing.isEmpty()) {
            server.markWorldsDirty();
        }
    }

    /** 仅在服务器主线程调用。退出前排空可能刚向该维度发布的任务，并重新检查加载票。 */
    public UnloadResult tryUnload(ResourceKey<Level> key) throws java.io.IOException {
        requireServerThread();
        if (failedLevels.contains(key)) {
            throw new IllegalStateException("Factory is in failed lifecycle state");
        }
        if (!dynamicLevels.contains(key)) {
            return UnloadResult.NOT_MANAGED;
        }
        ServerLevel level = server.getLevel(key);
        if (level == null) {
            throw new IllegalStateException("Managed factory disappeared without closing");
        }
        if (IndependentFactories.pendingUnloadWork(level) || hasActivity(level)) {
            return UnloadResult.BUSY;
        }

        IndependentFactories.beforeSave(server);
        if (hasActivity(level)) {
            return UnloadResult.BUSY;
        }
        level.save(null, true, false);
        // 开始发送卸载通知后，维度可能已部分关闭，不能继续更新。
        // 若关闭失败，保留名额并停止服务器，待重启时恢复。
        failedLevels.add(key);
        try {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
            level.close();
            if (!((MinecraftServerDimensionsAccessor) server).dimparallel_factory$levels().remove(key, level)) {
                throw new IllegalStateException("Factory changed while unloading");
            }
            server.markWorldsDirty();
        } catch (java.io.IOException | RuntimeException | Error failure) {
            server.halt(false);
            throw failure;
        }
        failedLevels.remove(key);
        dynamicLevels.remove(key);
        idleSince.remove(key);
        deferredSince.remove(key);
        retryIdleCheck.remove(key);
        capacity.stopConfirmed(key.location().toString());
        return UnloadResult.UNLOADED;
    }

    /** 忙碌工厂在下一个安全的刻末重试，避免每次定期检查都恰好错过。 */
    public void unloadIdleFactories() throws java.io.IOException {
        requireServerThread();
        if (!requests.isEmpty() || !closing.isEmpty()) {
            processRequests();
        }
        int tick = server.getTickCount();
        boolean scan = tick % 100 == 0;
        if (!scan && retryIdleCheck.isEmpty()) {
            return;
        }
        for (ResourceKey<Level> key : Set.copyOf(scan ? dynamicLevels : retryIdleCheck)) {
            retryIdleCheck.remove(key);
            if (isClosing(key)) {
                continue;
            }
            ServerLevel level = server.getLevel(key);
            if (level == null) {
                throw new IllegalStateException("Managed factory disappeared without closing");
            }
            if (IndependentFactories.pendingUnloadWork(level)) {
                retryIdleCheck.add(key);
                continue;
            }
            if (!level.players().isEmpty()) {
                idleSince.remove(key);
                deferredSince.remove(key);
                continue;
            }
            int since = idleSince.computeIfAbsent(key, ignored -> tick);
            if (tick - since >= IDLE_GRACE_TICKS) {
                // The final flush joins the global SavedData queue. Give existing writes
                // at most one scan period to drain. Never skip the flush or its checks.
                if (DimParallelConfig.overlapFactoryDataWrites
                    && !SaveQueueAccessor.dimparallel_factory$saveQueue().isDone()
                    && tick - deferredSince.computeIfAbsent(key, ignored -> tick) < 100) {
                    retryIdleCheck.add(key);
                    continue;
                }
                deferredSince.remove(key);
                tryUnload(key);
            }
        }
    }

    private static boolean hasActivity(ServerLevel level) {
        return !level.players().isEmpty()
            || net.neoforged.neoforge.common.world.chunk.ForcedChunkManager.hasForcedChunks(level)
            || FactoryUnloadSafety.hasSableTicketsOrUnknown(level)
            || level.getChunkSource().chunkMap.hasWork();
    }

    private void requireServerThread() {
        if (!server.isSameThread()) {
            throw new IllegalStateException("Factory lifecycle requires the server thread");
        }
    }
}
