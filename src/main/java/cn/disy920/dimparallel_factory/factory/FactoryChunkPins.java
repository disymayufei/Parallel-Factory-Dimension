package cn.disy920.dimparallel_factory.factory;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.console.CreativeConsoleSnapshot;
import cn.disy920.dimparallel_factory.factory.performance.FactoryHeat;
import cn.disy920.dimparallel_factory.factory.performance.FactoryHeatControl;
import cn.disy920.dimparallel_factory.factory.travel.SpacetimeGear;
import cn.disy920.dimparallel_factory.factory.vein.FactoryVein;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.world.chunk.TicketController;
import net.neoforged.neoforge.network.PacketDistributor;

public final class FactoryChunkPins {
    private FactoryChunkPins() {}
    private static final BlockPos OWNER = BlockPos.ZERO;
    public static final TicketController TICKETS = new TicketController(
        ResourceLocation.fromNamespaceAndPath("dimparallel_factory","factory_map"), (level, helper) -> {
            if (!DimensionTickCoordinator.serverFeaturesEnabled()) {
                return;
            }
            String id = level.dimension().location().toString();
            var service = FactoryRuntime.require(level.getServer());
            var keep = service.ownerOf(id).isPresent() && service.heatLock(id)==0 ? service.chunkPins(id) : Set.<Integer>of();
            var tickets = helper.getBlockTickets().get(OWNER);
            if (tickets != null) {
                for (long packed : tickets.ticking()) {
                    var pos = new ChunkPos(packed);
                    if (!keep.contains(FactoryVein.cell(pos.x,pos.z))) {
                        helper.removeTicket(OWNER,packed,true);
                    }
                }
            }
        });

    static int limit(FactoryHeat.Stage stage) {
        return switch (stage) {
            case NORMAL, TEST_FULL -> 40;
            case WATCH, WARN -> 20;
            case HALF, TEST_HALF -> 10;
            case LOW, TEST_LOW -> 5;
            case LOCKED -> 0;
        };
    }

    private static void apply(ServerLevel level,int cell,boolean add) {
        TICKETS.forceChunk(level,OWNER,FactoryVein.x(cell),FactoryVein.z(cell),add,true);
    }

    static void restore(ServerLevel level,FactoryService service,String id) throws IOException {
        // 卸载会清除试运行的临时状态。下次加载时按存档恢复为锁定状态。
        if (service.heatLock(id)!=0) {
            if (!service.chunkPins(id).isEmpty()) {
                lock(level,service,id,service.heatLock(id));
            }
            return;
        }
        for (int cell : service.chunkPins(id)) apply(level,cell,true);
    }

    public static void lock(ServerLevel level,FactoryService service,String id,long until) throws IOException {
        var old = service.chunkPins(id);
        service.heatLock(id,until);
        for (int cell : old) apply(level,cell,false);
    }
    public enum Action { READ, ADD, REMOVE }
    static Set<Integer> rectangle(int start, int end) {
        if (start<0 || start>=256 || end<0 || end>=256) {
            throw new IllegalArgumentException("区块超出工厂边界");
        }
        var cells=new LinkedHashSet<Integer>();
        for (int z=Math.min(start/16,end/16); z<=Math.max(start/16,end/16); z++)
            for (int x=Math.min(start%16,end%16); x<=Math.max(start%16,end%16); x++) cells.add(z*16+x);
        return cells;
    }
    public record Area(Request request, int end) implements CustomPacketPayload {
        public static final Type<Area> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory","pin_area"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Area> CODEC=StreamCodec.of((b,p)->{
            Request.CODEC.encode(b,p.request); b.writeByte(p.end);
        },b->new Area(Request.CODEC.decode(b),b.readUnsignedByte()));
        @Override
        public Type<Area> type() { return TYPE; }
    }
    public record Request(String id, Optional<UUID> subject, int cell, Action action) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory","pin_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC = StreamCodec.of((b,p)->{
            b.writeUtf(p.id,256); b.writeOptional(p.subject,(buf,u)->buf.writeUUID(u)); b.writeVarInt(p.cell); b.writeEnum(p.action);
        },b->new Request(b.readUtf(256),b.readOptional(buf->buf.readUUID()),b.readVarInt(),b.readEnum(Action.class)));
        @Override
        public Type<Request> type() {return TYPE;}

        public void handle(ServerPlayer p) {
            handle(p,cell);
        }

        public void handle(ServerPlayer p,int end) {
            UUID actor=subject.orElse(p.getUUID());
            if (!DimensionTickCoordinator.serverFeaturesEnabled()) { deny(p); return; }
            var server=p.serverLevel().getServer();
            var service=FactoryRuntime.require(server);
            if (!p.isAlive() || !SpacetimeGear.holdsUsableGear(p,false) || subject.isPresent() && !CreativeConsoleSnapshot.canUse(p)
                || service.ownerOf(id).isEmpty() || !service.canManage(id,actor)) { deny(p); return; }
            ResourceKey<Level> key=ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(id));
            var level=server.getLevel(key);
            var stage=FactoryHeatControl.stage(level,service,id);
            String message="";
            try {
                if (PublicFactory.ID.equals(id) && action == Action.ADD) {
                    throw new IllegalArgumentException(PublicFactory.NO_FORCE);
                }
                if (action!=Action.READ) {
                    var changed=rectangle(cell,end);
                    var loader=FactoryRuntime.loader(server);
                    if (loader.isClosing(key)) {
                        throw new IllegalStateException("工厂正在卸载，请稍后再试");
                    }
                    boolean add=action==Action.ADD;
                    var existing=service.chunkPins(id);
                    if (add && limit(stage)==0) {
                        throw new IllegalStateException("工厂停机中，无法新增强加载");
                    }
                    if (add) {
                        changed.removeAll(existing);
                    } else {
                        changed.retainAll(existing);
                    }
                    int free=Math.max(0,limit(stage)-existing.size());
                    if (add && changed.size()>free) {
                        throw new IllegalStateException("需新增 "+changed.size()+" 格，剩余 "+free+" 格，还差 "+(changed.size()-free)+" 格");
                    }
                    if (!changed.isEmpty()) {
                        if (add && level==null) {
                            level=loader.load(key).orElseThrow(()->new IllegalStateException("工厂加载名额已满"));
                        }
                        service.setPins(id,actor,changed,add,limit(stage));
                        if (level!=null) {
                            cn.disy920.dimparallel_factory.core.IndependentFactories.acquire(level);
                            for (int target : changed) apply(level,target,add);
                        }
                    }
                    message=(add?"已新增 ":"已取消 ")+changed.size()+" 个强加载区块";
                }
            } catch (IllegalArgumentException | IllegalStateException | SecurityException e) { message=e.getMessage(); }
            catch (IOException e) { message="无法保存强加载设置"; }
            PacketDistributor.sendToPlayer(p,new State(id,service.chunkPins(id),stage,true,message));
        }

        private void deny(ServerPlayer p) {
            PacketDistributor.sendToPlayer(p,new State(id,Set.of(),FactoryHeat.Stage.LOCKED,false,"没有该工厂的管理权限"));
        }
    }
    public record State(String id,Set<Integer> pins,FactoryHeat.Stage stage,boolean allowed,String message) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory","pin_map"));
        public static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=StreamCodec.of((b,p)->{
            b.writeUtf(p.id,256); b.writeCollection(p.pins,(buf,k)->buf.writeByte(k)); b.writeEnum(p.stage);
            b.writeBoolean(p.allowed); b.writeUtf(p.message);
        }, b->new State(b.readUtf(256),Set.copyOf(b.readList(buf->(int)buf.readUnsignedByte())),b.readEnum(FactoryHeat.Stage.class),b.readBoolean(),b.readUtf()));
        public int cap() {return limit(stage);}

        @Override
        public Type<State> type() {return TYPE;}
    }
}
