package cn.disy920.dimparallel_factory.factory.performance;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import cn.disy920.dimparallel_factory.core.BlockEntityProfile;
import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.console.CreativeConsoleSnapshot;
import cn.disy920.dimparallel_factory.factory.travel.SpacetimeGear;
import cn.disy920.dimparallel_factory.factory.vein.FactoryVein;
import cn.disy920.dimparallel_factory.factory.performance.DimensionTimings.Kind;
import java.util.EnumMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** 区块和机器耗时均为本次采样的累计纳秒数。只发送区内位置，不读取或同步容器数据。 */
public record FactoryLoadReport(int ticket, String message, int ticks, long levelNanos, boolean truncated,
                                long[] costs, Map<Kind, Heatmap> maps) implements CustomPacketPayload {
    public record Hotspot(long position, String type, long nanos, int calls) {}
    public record Cell(long nanos, int count, List<Hotspot> top) {}
    public record Heatmap(Cell total, Map<Integer,Cell> cells) {}
    public static final List<Kind> MAPPED = List.of(Kind.MACHINE,Kind.MOB,Kind.CHUNK);
    public long cost(Kind kind) { return costs[kind.ordinal()]; }
    public static final Cell EMPTY = new Cell(0, 0, List.of());
    public static final int RANKS = 4;
    public static final Type<FactoryLoadReport> TYPE = new Type<>(ResourceLocation.parse("dimparallel_factory:load_report"));
    public static final StreamCodec<RegistryFriendlyByteBuf,FactoryLoadReport> CODEC = StreamCodec.of((b,r) -> {
        b.writeInt(r.ticket);
        b.writeUtf(r.message);
        b.writeVarInt(r.ticks);
        b.writeVarLong(r.levelNanos);
        b.writeBoolean(r.truncated);
        if (r.ticks > 0) {
            for (Kind kind : Kind.values()) {
                b.writeVarLong(r.cost(kind));
            }
            for (Kind kind : MAPPED) {
                var map = r.maps.get(kind);
                writeCell(b,map.total);
                b.writeVarInt(map.cells.size());
                map.cells.forEach((index,cell) -> {
                    b.writeByte(index);
                    writeCell(b,cell);
                });
            }
        }
    }, b -> {
        int ticket = b.readInt();
        String message = b.readUtf();
        int ticks = b.readVarInt();
        long elapsed = b.readVarLong();
        boolean truncated = b.readBoolean();
        long[] costs = new long[Kind.values().length];
        var maps = new EnumMap<Kind,Heatmap>(Kind.class);
        if (ticks > 0) {
            for (Kind kind : Kind.values()) {
                costs[kind.ordinal()] = b.readVarLong();
            }
            for (Kind kind : MAPPED) {
                maps.put(kind,readMap(b));
            }
        }
        return new FactoryLoadReport(ticket,message,ticks,elapsed,truncated,costs,Map.copyOf(maps));
    });

    private static Heatmap readMap(RegistryFriendlyByteBuf b) {
        Cell total = readCell(b);
        int size = b.readVarInt();
        if (size < 0 || size > 256) {
            throw new IllegalArgumentException("区块统计数量超限");
        }
        Map<Integer,Cell> cells = new HashMap<>();
        for (int i=0; i<size; i++) {
            cells.put((int)b.readUnsignedByte(), readCell(b));
        }
        return new Heatmap(total,Map.copyOf(cells));
    }

    private static void writeCell(RegistryFriendlyByteBuf b, Cell cell) {
        b.writeVarLong(cell.nanos);
        b.writeVarInt(cell.count);
        b.writeByte(cell.top.size());
        for (var m : cell.top) {
            b.writeLong(m.position);
            b.writeUtf(m.type, 96);
            b.writeVarLong(m.nanos);
            b.writeVarInt(m.calls);
        }
    }

    private static Cell readCell(RegistryFriendlyByteBuf b) {
        long nanos = b.readVarLong();
        int count = b.readVarInt();
        int size = b.readUnsignedByte();
        if (size > RANKS) {
            throw new IllegalArgumentException("机器统计数量超限");
        }
        List<Hotspot> top = new ArrayList<>(size);
        for (int i=0; i<size; i++) {
            top.add(new Hotspot(b.readLong(), b.readUtf(96), b.readVarLong(), b.readVarInt()));
        }
        return new Cell(nanos, count, List.copyOf(top));
    }

    @Override
    public Type<FactoryLoadReport> type() { return TYPE; }

    public record Request(int ticket, String dimension) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.parse("dimparallel_factory:load_sample"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC = StreamCodec.of(
            (b,r) -> { b.writeInt(r.ticket); b.writeUtf(r.dimension,256); },
            b -> new Request(b.readInt(),b.readUtf(256)));

        @Override
        public Type<Request> type() { return TYPE; }

        public boolean allowed(ServerPlayer player) {
            if (!DimensionTickCoordinator.serverFeaturesEnabled() || !player.isAlive() || !SpacetimeGear.holdsUsableGear(player,false)) {
                return false;
            }
            var service = FactoryRuntime.require(player.serverLevel().getServer());
            return service.ownerOf(dimension).isPresent() &&
                (service.canManage(dimension, player.getUUID()) || CreativeConsoleSnapshot.canUse(player)
                    || (PublicFactory.ID.equals(dimension) && player.hasPermissions(2)));
        }

        public void fail(ServerPlayer player, String message) {
            PacketDistributor.sendToPlayer(player,new FactoryLoadReport(ticket,message,0,0,false,new long[Kind.values().length],Map.of()));
        }

        public void handle(ServerPlayer player) {
            if (!NetworkRegistry.hasChannel(player.connection,FactoryLoadReport.TYPE.id())) {
                return;
            }
            if (!allowed(player)) {
                fail(player,"请持齿轮并确认工厂管理权限");
                return;
            }
            var server = player.serverLevel().getServer();
            ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(dimension));
            var level = server.getLevel(key);
            if (level == null || !(level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)
                    || FactoryRuntime.loader(server).isClosing(key)) {
                fail(player,"工厂未加载或正在卸载");
                return;
            }
            if (FactoryHeatControl.stage(level, FactoryRuntime.require(server), dimension) == FactoryHeat.Stage.LOCKED) {
                fail(player,"已冻结，请先申请试运行再采样");
                return;
            }
            BlockEntityProfile.start(level,player,this);
        }
    }

    /** 每个位置只输入一次。保留每格及全厂各四个热点，避免对十万个位置全量排序。 */
    public static final class Builder {
        private final Bucket[] cells = new Bucket[256];
        private final Bucket total = new Bucket();

        public void add(long position, String type, long nanos, int calls) {
            int i = FactoryVein.cell(BlockPos.getX(position) >> 4, BlockPos.getZ(position) >> 4);
            if (i < 0 || calls <= 0) {
                return;
            }
            if (cells[i] == null) {
                cells[i] = new Bucket();
            }
            cells[i].add(position,type,nanos,calls);
            total.add(position,type,nanos,calls);
        }

        public Heatmap build() {
            Map<Integer, Cell> result = new HashMap<>();
            for (int i=0; i<cells.length; i++) {
                if (cells[i] != null) {
                    result.put(i,cells[i].snapshot());
                }
            }
            return new Heatmap(total.snapshot(),Map.copyOf(result));
        }
    }

    private static final class Bucket {
        private final List<Hotspot> top = new ArrayList<>(RANKS+1);
        private long sum;
        private int count;

        void add(long position, String type, long nanos, int calls) {
            sum += nanos;
            count++;
            int index = 0;
            while (index < top.size() && top.get(index).nanos >= nanos) {
                index++;
            }
            if (index < RANKS) {
                top.add(index,new Hotspot(position,type.length() <= 96 ? type : type.substring(0,96),nanos,calls));
                if (top.size() > RANKS) {
                    top.remove(RANKS);
                }
            }
        }

        Cell snapshot() { return new Cell(sum,count,List.copyOf(top)); }
    }
}
