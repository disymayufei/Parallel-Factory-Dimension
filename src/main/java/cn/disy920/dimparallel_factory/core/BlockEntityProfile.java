package cn.disy920.dimparallel_factory.core;

import cn.disy920.dimparallel_factory.factory.performance.FactoryHeatControl;
import cn.disy920.dimparallel_factory.factory.performance.FactoryLoadReport;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.performance.FactoryHeat;
import cn.disy920.dimparallel_factory.factory.performance.DimensionTimings;
import cn.disy920.dimparallel_factory.factory.performance.DimensionTimings.Kind;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import java.util.function.Consumer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.brigadier.CommandDispatcher;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.jetbrains.annotations.Nullable;

/** 只有目标维度线程写样本。服务器在所有维度结束后读取，避免跨线程查询世界。 */
public final class BlockEntityProfile {
    private static final int TICKS = 20;
    private static final int LIMIT = 100_000;
    private static volatile @Nullable BlockEntityProfile active;
    private static final WeakHashMap<ServerPlayer,Integer> LAST_REQUEST = new WeakHashMap<>();
    private final @Nullable CommandSourceStack source;
    private final @Nullable Viewer viewer;
    private record Viewer(ServerPlayer player, FactoryLoadReport.Request request) {}
    private long levelNanos;
    private Thread samplingThread;
    private final DimensionTimings timings = new DimensionTimings();
    private final Long2ObjectOpenHashMap<Cost> mobs = new Long2ObjectOpenHashMap<>();
    private final ServerLevel level;
    private final Long2ObjectOpenHashMap<Cost> machines = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Cost> chunks = new Long2ObjectOpenHashMap<>();
    private volatile int ticks;
    private int elapsed;
    private boolean truncated;
    private String thread;

    private BlockEntityProfile(ServerLevel level, @Nullable CommandSourceStack source, @Nullable Viewer viewer) {
        this.source = source;
        this.level = level;
        this.viewer = viewer;
    }

    public static void start(ServerLevel level, ServerPlayer player, FactoryLoadReport.Request request) {
        int now = level.getServer().getTickCount();
        Integer last = LAST_REQUEST.get(player);
        if (active != null) {
            request.fail(player,"已有维度正在采样，请稍后重试");
        } else if (last != null && now-last < 200) {
            request.fail(player,"请再等 " + (200-(now-last)+19)/20 + " 秒后采样");
        } else {
            LAST_REQUEST.put(player,now);
            active = new BlockEntityProfile(level,null,new Viewer(player,request));
        }
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("factoryprofile")
            .requires(s -> s.hasPermission(2) && DimensionTickCoordinator.serverFeaturesEnabled())
            .executes(context -> {
                var source = context.getSource();
                if (active != null) {
                    source.sendFailure(Component.literal("已有维度正在采样，请稍后再试。"));
                    return 0;
                }
                active = new BlockEntityProfile(source.getLevel(),source,null);
                source.sendSuccess(() -> Component.literal("正在采样 " + source.getLevel().dimension().location()
                    + " 的方块实体，完成 " + TICKS + " 次维度更新后自动报告。"), false);
                return 1;
            }));
    }

    public static @Nullable BlockEntityProfile begin(Level level) {
        var profile = active;
        if (profile == null || profile.level != level || profile.ticks >= TICKS) {
            return null;
        }
        if (profile.viewer != null) {
            return current(level);
        }
        profile.ticks++;
        profile.thread = Thread.currentThread().getName();
        return profile;
    }

    public static void beginLevel(ServerLevel level) {
        var p = active;
        if (p != null && p.level == level && p.viewer != null && p.ticks < TICKS
                && !FactoryHeatControl.simulationPaused(level) && level.getServer().tickRateManager().runsNormally()) {
            p.samplingThread = Thread.currentThread();
        }
    }

    public static @Nullable BlockEntityProfile current(Level level) {
        var p = active;
        return p != null && p.level == level && p.samplingThread == Thread.currentThread() ? p : null;
    }

    public static @Nullable DimensionTimings currentTimings() {
        var p = active;
        return p != null && p.samplingThread == Thread.currentThread() ? p.timings : null;
    }

    public static void endLevel(ServerLevel level, long nanos) {
        var p = current(level);
        if (p != null) {
            p.samplingThread = null;
            p.levelNanos += nanos;
            p.ticks++;
        }
    }

    public void measureEntity(Entity entity, Consumer<Entity> action) {
        if (!(entity instanceof Mob) || entity.isRemoved()) {
            action.accept(entity);
            return;
        }
        long id = entity.getId();
        Cost mob = mobs.get(id);
        if (mob == null && mobs.size() < LIMIT) {
            mob = new Cost(entity.blockPosition().asLong(),BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
            mobs.put(id,mob);
        }
        timings.enter(Kind.MOB);
        try {
            action.accept(entity);
        } finally {
            long nanos = timings.exit();
            if (mob != null) {
                mob.nanos += nanos;
                mob.count++;
            } else {
                truncated = true;
            }
        }
    }

    public void measureChunk(ChunkPos pos, Runnable action) {
        timings.enter(Kind.CHUNK);
        try {
            action.run();
        } finally {
            long nanos = timings.exit();
            if (cn.disy920.dimparallel_factory.factory.FactoryTerrain.containsChunk(pos.x,pos.z)) {
                Cost cost = chunk(pos.getMiddleBlockPosition(0));
                cost.nanos += nanos;
                cost.count++;
            }
        }
    }

    public void measure(TickingBlockEntity ticker, Operation<Void> tick) {
        BlockPos pos = ticker.getPos();
        long key = pos == null ? 0 : pos.asLong();
        Cost machine = pos == null ? null : machines.get(key);
        if (machine == null && pos != null) {
            if (machines.size() >= LIMIT) {
                truncated = true;
            } else {
                // 更新器在 tick 内可能被替换，必须提前读取类型。
                machine = new Cost(key, ticker.getType());
                machines.put(key, machine);
            }
        }
        timings.enter(Kind.MACHINE);
        try {
            tick.call(ticker);
        } finally {
            long nanos = timings.exit();
            if (machine != null) {
                machine.nanos += nanos;
                machine.count++;
                if (viewer == null) {
                    chunk(pos).nanos += nanos;
                }
            }
        }
    }

    private Cost chunk(BlockPos pos) {
        long key = ChunkPos.asLong(pos);
        Cost chunk = chunks.get(key);
        if (chunk == null) {
            chunk = new Cost(key, "");
            chunks.put(key, chunk);
        }
        return chunk;
    }

    /** 最后一次单独统计参与遍历的更新器，包含因区块状态未执行 tick 的机器。 */
    public void countBindings(List<TickingBlockEntity> tickers) {
        if (viewer != null || ticks != TICKS) {
            return;
        }
        for (var ticker : tickers) {
            if (ticker.isRemoved()) {
                continue;
            }
            BlockPos pos = ticker.getPos();
            if (pos != null) {
                chunk(pos).count++;
            }
        }
    }

    public static void finishTick(MinecraftServer server) {
        var p = active;
        if (p == null || p.level.getServer() != server) {
            return;
        }
        if (IndependentFactories.busy(p.level)) {
            if (p.ticks >= TICKS) {
                IndependentFactories.deferWhileBusy(p.level);
            }
            return;
        }
        if (p.viewer != null && server.getPlayerList().getPlayer(p.viewer.player.getUUID()) != p.viewer.player) {
            active = null;
            return;
        }
        if (server.getLevel(p.level.dimension()) != p.level || ++p.elapsed > 200) {
            active = null;
            if (p.viewer != null) {
                p.viewer.request.fail(p.viewer.player,"工厂已卸载或采样超时");
            } else {
                p.source.sendFailure(Component.literal("目标维度已卸载或采样超时，请在维度正常运行时重试。"));
            }
        } else if (p.viewer != null && (p.ticks == TICKS || FactoryHeatControl.stage(p.level,
                FactoryRuntime.require(server),p.viewer.request.dimension()) == FactoryHeat.Stage.LOCKED)) {
            active = null;
            p.sendMap(p.viewer);
        } else if (p.ticks == TICKS) {
            active = null;
            p.report();
        }
    }

    private void sendMap(Viewer target) {
        if (!target.request.allowed(target.player)) {
            target.request.fail(target.player,"已失去权限或未手持齿轮");
            return;
        }
        if (ticks == 0) {
            target.request.fail(target.player,"没有完整样本，请在工厂运行时重试");
            return;
        }
        var maps = Map.of(Kind.MACHINE,heatmap(machines,false),Kind.MOB,heatmap(mobs,false),Kind.CHUNK,heatmap(chunks,true));
        PacketDistributor.sendToPlayer(target.player,new FactoryLoadReport(target.request.ticket(),"",ticks,levelNanos,
            truncated,timings.summary(levelNanos),maps));
    }

    private static FactoryLoadReport.Heatmap heatmap(Long2ObjectOpenHashMap<Cost> entries, boolean chunkKeys) {
        var map = new FactoryLoadReport.Builder();
        for (Cost cost : entries.values()) {
            long position = chunkKeys ? new ChunkPos(cost.key).getMiddleBlockPosition(0).asLong() : cost.key;
            map.add(position,cost.type,cost.nanos,cost.count);
        }
        return map.build();
    }

    public static void clear(MinecraftServer server) {
        LAST_REQUEST.clear();
        var p = active;
        if (p != null && p.level.getServer() == server) {
            active = null;
        }
    }

    private void report() {
        send(level.dimension().location() + " | 末次线程 " + thread + " | " + ticks + " tick 内更新 "
            + machines.size() + " 个位置" + (truncated ? "（已达统计上限，耗时仅含前十万个位置）" : ""));
        for (Cost c : top(chunks.values(), cost -> cost.nanos)) {
            send("耗时区块 " + location(c) + " | " + ms(c) + " | 已登记 " + c.count);
        }
        for (Cost c : top(machines.values(), cost -> cost.nanos)) {
            send(c.type + " @ " + BlockPos.of(c.key).toShortString() + " | " + ms(c) + " | 更新 " + c.count + " 次");
        }
        for (Cost c : top(chunks.values(), cost -> cost.count)) {
            send("登记密集区块 " + location(c) + " | 已登记 " + c.count);
        }
    }

    private static String location(Cost cost) {
        var chunk = new ChunkPos(cost.key);
        return chunk + " | 中心 X/Z " + chunk.getMiddleBlockX() + " " + chunk.getMiddleBlockZ();
    }

    private void send(String text) {
        source.sendSuccess(() -> Component.literal(text), false);
    }

    private String ms(Cost cost) {
        return String.format(Locale.ROOT, "%.4f ms/tick", cost.nanos / (ticks * 1_000_000.0));
    }

    private static List<Cost> top(Iterable<Cost> entries, java.util.function.ToLongFunction<Cost> metric) {
        var order = Comparator.comparingLong(metric);
        var best = new PriorityQueue<>(5, order);
        for (Cost cost : entries) {
            if (metric.applyAsLong(cost) > 0 && (best.size() < 5 || order.compare(cost, best.element()) > 0)) {
                if (best.size() == 5) {
                    best.remove();
                }
                best.add(cost);
            }
        }
        var sorted = new ArrayList<>(best);
        sorted.sort(order.reversed());
        return sorted;
    }

    private static final class Cost {
        final long key;
        final String type;
        long nanos;
        int count;

        Cost(long key, String type) {
            this.key = key;
            this.type = type;
        }
    }
}
