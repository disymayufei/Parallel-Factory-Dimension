package cn.disy920.dimparallel_factory.factory.performance;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import cn.disy920.dimparallel_factory.factory.FactoryLevelData;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.console.FactoryDisplayName;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import java.io.IOException;

/** 记录维度每刻的实际耗时，覆盖原版串行和并行两种执行路径。 */
public final class FactoryTickMonitor {
    private static final int WINDOW = 200;
    private static final ConcurrentHashMap<ServerLevel, Long> STARTED = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ServerLevel, FactoryTickSamples> SAMPLES = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ServerLevel, FactoryTickSamples> QUEUE_SAMPLES = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ServerLevel, Long> COST_THIS_TICK = new ConcurrentHashMap<>();
    private static final java.util.Map<ServerLevel, FactoryPressureStreak> STREAKS = new java.util.IdentityHashMap<>();
    private static final java.util.Map<MinecraftServer, ActiveClock> CLOCKS = new java.util.IdentityHashMap<>();

    private static final class ActiveClock {
        long start, previousEnd, activeTime;
        void begin(long now, long targetInterval) {
            // 计入相邻服务器刻之间的正常休眠时间，扣除暂停或挂起的时间。
            if (previousEnd != 0) {
                activeTime += Math.min(now - previousEnd, targetInterval);
            }
            start = now;
        }

        long finish(long now) { activeTime += now - start; previousEnd = now; return activeTime; }

        long current(long now, long targetInterval) {
            return start > previousEnd ? activeTime + now - start
                : activeTime + Math.min(now - previousEnd, targetInterval);
        }
    }

    public static void beginLevel(ServerLevel level) {
        if (isFactory(level)) {
            FactoryHeatControl.begin(level);
            STARTED.put(level, System.nanoTime());
            cn.disy920.dimparallel_factory.core.BlockEntityProfile.beginLevel(level);
        }
    }

    public static void endLevel(ServerLevel level) {
        Long started = STARTED.remove(level);
        if (started == null) {
            return;
        }
        long ended = System.nanoTime();
        long elapsed = ended - started;
        if (elapsed >= 0) {
            cn.disy920.dimparallel_factory.core.BlockEntityProfile.endLevel(level,elapsed);
            if (level.getLevelData() instanceof FactoryLevelData data) {
                var mode = mode(level);
                long time = data.getGameTime();
                IndependentFactories.publish(() -> {
                    COST_THIS_TICK.put(level, elapsed);
                    data.cadence().record(ended, time, mode);
                });
            } else {
                IndependentFactories.publish(() -> COST_THIS_TICK.put(level, elapsed));
            }
        }
    }

    private static FactoryCadence.Mode mode(ServerLevel level) {
        if (IndependentFactories.independentWorker()) {
            return level.players().isEmpty()
                ? FactoryCadence.Mode.INDEPENDENT_EMPTY : FactoryCadence.Mode.INDEPENDENT_PLAYERS;
        }
        return DimensionTickCoordinator.isParallelThread() ? FactoryCadence.Mode.JOINED_WORKER : FactoryCadence.Mode.MAIN;
    }

    static void recordCost(ServerLevel level, long cost) {
        SAMPLES.computeIfAbsent(level, ignored -> new FactoryTickSamples(WINDOW)).record(cost);
    }

    static void resetSamples(ServerLevel level) {
        SAMPLES.remove(level);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void startServerTick(ServerTickEvent.Pre event) {
        if (!cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()) {
            return;
        }
        var server = event.getServer();
        CLOCKS.computeIfAbsent(server, ignored -> new ActiveClock()).begin(System.nanoTime(), server.tickRateManager().nanosecondsPerTick());
    }

    @SubscribeEvent
    public void finishServerTick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var clock = CLOCKS.get(server);
        if (clock == null) {
            return;
        }
        long now = clock.finish(System.nanoTime());
        var service = FactoryRuntime.require(server);
        if (server.getTickCount()%30 == 0) {
            FactoryHeatControl.remind(server,service);
        }
        if (COST_THIS_TICK.isEmpty()) {
            return;
        }
        for (var level : server.getAllLevels()) {
            finishSample(level, now);
        }
    }

    /** A late factory can run again before the next Post event. Consume the preceding sample once. */
    public static void finishBeforeResuming(ServerLevel level) {
        if (COST_THIS_TICK.containsKey(level)) {
            var server = level.getServer();
            var clock = CLOCKS.get(server);
            if (clock != null) {
                finishSample(level, clock.current(System.nanoTime(), server.tickRateManager().nanosecondsPerTick()));
            }
        }
    }

    private static void finishSample(ServerLevel level, long now) {
        Long cost = COST_THIS_TICK.remove(level);
        if (cost == null) {
            return;
        }
        var server = level.getServer();
        var service = FactoryRuntime.require(server);
        FactoryHeatControl.finish(level, now, cost, server.tickRateManager().runsNormally());
        var streak = STREAKS.computeIfAbsent(level, ignored -> new FactoryPressureStreak());
        long sample = server.tickRateManager().runsNormally() ? cost : 0;
        boolean due = cn.disy920.dimparallel_factory.core.IndependentFactories.enabled()
            ? streak.nextSample(now, sample) : streak.due(server.getTickCount(), now, sample);
        if (!due) {
            return;
        }
        String id = level.dimension().location().toString();
        var owner = service.ownerOf(id);
        if (owner.isEmpty()) { streak.fulfilled(); return; }
        try {
            var unlocked = service.unlockForPressure(id, candidate -> server.levelKeys().stream()
                .anyMatch(key -> key.location().toString().equals(candidate)));
            streak.fulfilled();
            if (unlocked.isPresent()) {
                var player = server.getPlayerList().getPlayer(owner.get());
                if (player != null) {
                    deliverUnlocks(player);
                }
            }
        } catch (IOException e) {
            streak.retryLater(now);
            com.mojang.logging.LogUtils.getLogger().error("Could not save overload unlock for {}", id, e);
        }
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled() && event.getEntity() instanceof ServerPlayer p) {
            deliverUnlocks(p);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void syncFreezeAfterTick(ServerTickEvent.Post event) {
        if (cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()) {
            FactoryHeatControl.syncClientClocks(event.getServer(), false);
        }
    }

    private static void deliverUnlocks(ServerPlayer player) {
        var service = FactoryRuntime.require(player.serverLevel().getServer());
        var delivered = new java.util.ArrayList<String>();
        for (String id : service.ownedFactories(player.getUUID())) {
            String source = service.noticeFrom(id);
            if (source.isEmpty()) {
                continue;
            }
            String name = player.getGameProfile().getName() + "的" + FactoryDisplayName.suffixOrDefault(service.suffix(source));
            String label = "「" + name + "」" + (name.endsWith("工厂维度") ? "" : "工厂维度");
            player.sendSystemMessage(Component.literal("您当前的" + label + "压力过大，已为您解锁一个新的工厂维度用于分散负载！")
                .withStyle(ChatFormatting.YELLOW));
            delivered.add(id);
        }
        try { service.clearNotices(delivered); }
        catch (IOException e) { com.mojang.logging.LogUtils.getLogger().error("Could not acknowledge factory unlock notice", e); }
    }

    @SubscribeEvent
    public void onUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            STARTED.remove(level);
            SAMPLES.remove(level);
            QUEUE_SAMPLES.remove(level);
            COST_THIS_TICK.remove(level);
            STREAKS.remove(level);
            FactoryHeatControl.forget(level);
        }
    }

    public static Optional<FactoryTickSamples.Snapshot> snapshot(ServerLevel level) {
        var samples = SAMPLES.get(level);
        return samples == null ? Optional.empty() : samples.snapshot();
    }

    public static void recordQueue(ServerLevel level, long nanos) {
        if (isFactory(level)) {
            QUEUE_SAMPLES.computeIfAbsent(level, ignored -> new FactoryTickSamples(WINDOW)).record(nanos);
        }
    }

    public static Optional<FactoryTickSamples.Snapshot> queueSnapshot(ServerLevel level) {
        var samples = QUEUE_SAMPLES.get(level);
        return samples == null ? Optional.empty() : samples.snapshot();
    }

    public static void forgetServer(MinecraftServer server) {
        STARTED.keySet().removeIf(level -> level.getServer() == server);
        SAMPLES.keySet().removeIf(level -> level.getServer() == server);
        QUEUE_SAMPLES.keySet().removeIf(level -> level.getServer() == server);
        COST_THIS_TICK.keySet().removeIf(level -> level.getServer() == server);
        STREAKS.keySet().removeIf(level -> level.getServer() == server);
        CLOCKS.remove(server);
        FactoryHeatControl.forgetServer(server);
    }

    private static boolean isFactory(ServerLevel level) {
        return cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled() && level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator;
    }
}
