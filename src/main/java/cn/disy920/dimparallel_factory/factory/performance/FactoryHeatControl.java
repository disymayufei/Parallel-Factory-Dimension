package cn.disy920.dimparallel_factory.factory.performance;

import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import cn.disy920.dimparallel_factory.factory.FactoryChunkPins;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.FactoryService;
import cn.disy920.dimparallel_factory.factory.console.FactoryDisplayName;
import cn.disy920.dimparallel_factory.factory.travel.SpacetimeGear;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundTickingStatePacket;
import net.minecraft.network.protocol.game.ClientboundTickingStepPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNull;

/** 各工厂独立调度模拟。所有维度工作线程完成本轮更新后，服务器主线程再更新过热阶段。 */
public final class FactoryHeatControl {
    private static final ConcurrentHashMap<ServerLevel, Frame> LEVELS = new ConcurrentHashMap<>();
    // 仅在服务器主线程访问。玩家重生后，其连接对应的世界实例会更换。
    private static final Map<ServerPlayer, ServerLevel> FROZEN_CLIENTS = new WeakHashMap<>();

    private static final class Frame {
        final FactoryHeat heat;
        int round;
        final TickRateManager paused = new TickRateManager() {
            @Override
            public boolean isEntityFrozen(Entity entity) { return !(entity instanceof Player); }
        };
        volatile boolean allowed = true;
        long lastSample;

        Frame(boolean locked, int phase) {
            heat = new FactoryHeat(locked);
            this.round = phase;
            paused.setFrozen(true);
            paused.tick();
        }
    }

    static void begin(ServerLevel level) {
        var frame = LEVELS.computeIfAbsent(level, l -> {
            var registry = FactoryRuntime.require(l.getServer());
            String id = l.dimension().location().toString();
            return registry.ownerOf(id).isEmpty() ? null : new Frame(registry.heatLock(id)!=0, id.hashCode());
        });
        if (frame == null) {
            return;
        }
        int divisor = frame.heat.stage().divisor;
        // 每次调度都计一轮，包括降频跳过的轮次。按主世界刻取模会让慢工厂一直错过运行机会。
        frame.round++;
        frame.allowed = divisor > 0 && Math.floorMod(frame.round, divisor) == 0;
        if (!frame.allowed) {
            frame.paused.setTickRate(level.getServer().tickRateManager().tickrate());
        }
    }

    public static boolean simulationPaused(ServerLevel level) {
        var frame = LEVELS.get(level);
        return frame != null && !frame.allowed;
    }

    public static TickRateManager clock(ServerLevel level, TickRateManager serverClock) {
        var frame = LEVELS.get(level);
        return frame != null && !frame.allowed ? frame.paused : serverClock;
    }

    public static void syncClientClocks(MinecraftServer server, boolean vanillaBroadcast) {
        var clock = server.tickRateManager();
        for (var player : server.getPlayerList().getPlayers()) {
            var level = player.serverLevel();
            var frame = LEVELS.get(level);
            if (frame != null && frame.heat.stage() == FactoryHeat.Stage.LOCKED) {
                if (FROZEN_CLIENTS.put(player, level) != level || vanillaBroadcast) {
                    player.connection.send(new ClientboundTickingStatePacket(clock.tickrate(), true));
                    player.connection.send(new ClientboundTickingStepPacket(0));
                }
            } else if (FROZEN_CLIENTS.remove(player) != null) {
                clock.updateJoiningPlayer(player);
            }
        }
    }

    static void finish(ServerLevel level, long now, long cost, boolean running) {
        var frame = LEVELS.get(level);
        if (frame == null || frame.heat.stage().recordsCost(running, frame.allowed)) {
            FactoryTickMonitor.recordCost(level, cost);
        }
        if (frame == null) {
            return;
        }
        if (!running) { frame.heat.interrupt(); return; }
        if (!frame.allowed) {
            return;
        }
        var before=frame.heat.stage();
        frame.lastSample=now;
        frame.heat.sample(now, cost);
        var after=frame.heat.stage();
        if (before == after) {
            return;
        }
        var server=level.getServer();
        var service=FactoryRuntime.require(server);
        String id=level.dimension().location().toString();
        try {
            if (after == FactoryHeat.Stage.LOCKED) {
                FactoryChunkPins.lock(level, service, id, before.trial() ? System.currentTimeMillis()+60000 : 1);
            }
            if (before == FactoryHeat.Stage.TEST_FULL && after == FactoryHeat.Stage.NORMAL) {
                service.heatLock(id,0);
            }
        } catch (IOException failure) { throw new IllegalStateException("无法保存工厂过热保护状态",failure); }
        UUID owner = service.ownerOf(id).orElseThrow();
        String ownerName = FactoryDisplayName.playerName(server, owner);
        String suffix = service.suffix(id);
        String detail = after == FactoryHeat.Stage.LOCKED ? frame.heat.lockDetail() : after.label;
        if (after == FactoryHeat.Stage.LOCKED) {
            com.mojang.logging.LogUtils.getLogger().warn("[factory-heat] {} 已冻结，{}", id, detail);
        }
        for (var player : server.getPlayerList().getPlayers()) {
            if (service.canManage(id, player.getUUID()) || player.serverLevel() == level) {
                player.sendSystemMessage(notice(after, player.getUUID(), owner, ownerName, suffix, detail));
            }
        }
    }

    static Component notice(FactoryHeat.Stage stage, UUID recipient, UUID owner, String ownerName, String suffix, String detail) {
        String factory = (owner.equals(recipient) ? "你" : ownerName) + "的" + FactoryDisplayName.suffixOrDefault(suffix);
        String prefix = "检测到" + factory;
        return switch (stage) {
            case WATCH -> Component.literal(prefix + "负载高").withStyle(ChatFormatting.YELLOW);
            case WARN -> Component.literal(prefix + "负载高，持续超限将限速").withStyle(ChatFormatting.YELLOW);
            case HALF -> Component.literal(prefix + "负载过高，已限速处理").withStyle(ChatFormatting.GOLD);
            case LOW -> Component.literal(prefix + "负载极高，已限速处理").withStyle(ChatFormatting.RED);
            case LOCKED -> Component.literal(prefix + "负载极高，已暂时冻结" +
                (stage.label.equals(detail) ? "" : "（" + detail + "）")).withStyle(ChatFormatting.RED);
            case NORMAL -> Component.literal(factory + "负载已恢复正常").withStyle(ChatFormatting.GREEN);
            case TEST_LOW, TEST_HALF, TEST_FULL -> Component.literal(factory + " · " + detail).withStyle(ChatFormatting.YELLOW);
        };
    }

    public static FactoryHeat.Stage stage(@Nullable ServerLevel level, FactoryService service, String id) {
        var frame=level==null ? null : LEVELS.get(level);
        return frame!=null ? frame.heat.stage() : service.heatLock(id)!=0 ? FactoryHeat.Stage.LOCKED : FactoryHeat.Stage.NORMAL;
    }

    public static @NotNull String description(@Nullable ServerLevel level, FactoryHeat.Stage stage) {
        var frame=level == null ? null : LEVELS.get(level);
        return frame == null ? stage.label : frame.heat.description(frame.lastSample);
    }

    static void remind(MinecraftServer server, FactoryService service) {
        var alerts = new java.util.ArrayList<String>();
        for (String id : service.dimensions()) {
            var key=net.minecraft.resources.ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(id));
            var stage=stage(server.getLevel(key),service,id);
            if (stage != FactoryHeat.Stage.NORMAL && stage != FactoryHeat.Stage.WATCH) {
                alerts.add(id);
            }
        }
        if (alerts.isEmpty()) {
            return;
        }
        for (var p : server.getPlayerList().getPlayers()) {
            if (!(p.getMainHandItem().getItem() instanceof SpacetimeGear || p.getOffhandItem().getItem() instanceof SpacetimeGear)) {
                continue;
            }
            for (String id : alerts) {
                if (!service.canManage(id,p.getUUID())) {
                    continue;
                }
                var key=net.minecraft.resources.ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(id));
                var level=server.getLevel(key);
                var owner=service.ownerOf(id).orElseThrow();
                var current = stage(level, service, id);
                p.displayClientMessage(notice(current, p.getUUID(), owner, FactoryDisplayName.playerName(server,owner),
                    service.suffix(id), description(level,current)), true);
                break;
            }
        }
    }

    public static boolean blocksFreight(@Nullable Level level) {
        if (!(level instanceof ServerLevel world) || !cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()
                || !(world.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)) {
            return false;
        }
        var service=FactoryRuntime.require(world.getServer());
        String id=world.dimension().location().toString();
        return service.ownerOf(id).isPresent() && service.heatLock(id)!=0;
    }

    public static void trial(MinecraftServer server, java.util.UUID subject, String id) {
        var service=FactoryRuntime.require(server);
        if (!service.canManage(id, subject)) {
            throw new SecurityException("没有管理该工厂的权限");
        }
        long retry=service.heatLock(id);
        if (retry==0) {
            throw new IllegalStateException("该工厂未锁定");
        }
        if (retry>System.currentTimeMillis()) {
            throw new IllegalStateException("试运行失败，请在冷却结束后重试");
        }
        var key=net.minecraft.resources.ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(id));
        var level=server.getLevel(key);
        if (level != null) {
            cn.disy920.dimparallel_factory.core.IndependentFactories.acquire(level);
        }
        var frame=level==null ? null : LEVELS.get(level);
        if (frame==null || FactoryRuntime.loader(server).isClosing(key)) {
            throw new IllegalStateException("请先进入工厂检修，再申请试运行");
        }
        frame.heat.startTrial();
        FactoryTickMonitor.resetSamples(level);
    }

    static void forget(ServerLevel level) { LEVELS.remove(level); }

    static void forgetServer(MinecraftServer server) {
        LEVELS.keySet().removeIf(l -> l.getServer()==server);
        FROZEN_CLIENTS.values().removeIf(l -> l.getServer()==server);
    }

    private FactoryHeatControl() {}
}
