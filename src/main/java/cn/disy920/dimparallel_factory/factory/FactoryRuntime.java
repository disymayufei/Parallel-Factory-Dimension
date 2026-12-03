package cn.disy920.dimparallel_factory.factory;

import cn.disy920.dimparallel_factory.ModIdentity;

import java.io.IOException;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.NotNull;

/** 每个服务器实例使用独立的注册表；初始化时遇到损坏数据须拒绝启用。 */
public final class FactoryRuntime {
    private static final Map<MinecraftServer, FactoryService> SERVICES = new IdentityHashMap<>();
    private static final Map<MinecraftServer, FactoryDimensionLoader> LOADERS = new IdentityHashMap<>();
    private FactoryRuntime() {}

    public static synchronized void start(@NotNull MinecraftServer server) throws IOException {
        if (SERVICES.containsKey(server)) {
            throw new IllegalStateException("Factory service already started");
        }
        FactoryService service = FactoryService.open(ModIdentity.storage(server.getWorldPath(LevelResource.ROOT).resolve("data"), "_factories.dat"));
        SERVICES.put(server, service);
    }

    public static synchronized @NotNull FactoryService require(@NotNull MinecraftServer server) {
        FactoryService service = SERVICES.get(server);
        if (service == null) {
            throw new IllegalStateException("Factory service is not initialized");
        }
        return service;
    }

    /** 在原版世界初始化完成后、接受玩家连接前调用。 */
    public static synchronized void activate(@NotNull MinecraftServer server) throws IOException {
        if (LOADERS.containsKey(server)) {
            throw new IllegalStateException("Factory loader already initialized");
        }
        FactoryService service = require(server);
        FactoryDimensionLoader loader = new FactoryDimensionLoader(server, service, DimParallelConfig.maxLoadedFactories);
        var worldDirectory = server.getWorldPath(LevelResource.ROOT);
        for (String dimension : service.dimensions().stream().sorted().toList()) {
            // 重启后工厂恢复锁定状态，不能恢复试运行期间的临时选择。
            if (service.heatLock(dimension) != 0 && !service.chunkPins(dimension).isEmpty()) {
                service.heatLock(dimension, service.heatLock(dimension));
            }
            ResourceLocation location = ResourceLocation.tryParse(dimension);
            if (location == null) {
                throw new IOException("Invalid registered factory dimension: " + dimension);
            }
            ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, location);
            var existing = server.getLevel(key);
            if (existing != null) {
                if (!(existing.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)) {
                    throw new IOException("Registered factory ID is occupied by a different world: " + dimension);
                }
                FactoryChunkPins.restore(existing,service,dimension);
                continue;
            }
            var folder = DimensionType.getStorageFolder(key, worldDirectory);
            if (service.suspended(dimension)) {
                continue;
            }
            var activity = FactoryRestartScan.scan(folder);
            if (activity.sableTickets() && !ModList.get().isLoaded("sable")) {
                throw new IOException("Factory " + dimension + " has Sable loading tickets but Sable is not installed");
            }
            if ((activity.requiresLoad() || !service.chunkPins(dimension).isEmpty()) && loader.load(key).isEmpty()) {
                throw new IOException("Factory load limit prevents restoration of " + dimension
                    + "; increase maxLoadedFactories before starting the server");
            }
        }
        LOADERS.put(server, loader);
    }

    public static synchronized @NotNull FactoryDimensionLoader loader(@NotNull MinecraftServer server) {
        FactoryDimensionLoader loader = LOADERS.get(server);
        if (loader == null) {
            throw new IllegalStateException("Factory loader is not initialized");
        }
        return loader;
    }

    public static synchronized void stop(@NotNull MinecraftServer server) {
        LOADERS.remove(server);
        SERVICES.remove(server);
    }

    public static synchronized void restoreClosingForStop(@NotNull MinecraftServer server) {
        var loader = LOADERS.get(server);
        if (loader != null) {
            loader.restoreClosingForStop();
        }
    }
}
