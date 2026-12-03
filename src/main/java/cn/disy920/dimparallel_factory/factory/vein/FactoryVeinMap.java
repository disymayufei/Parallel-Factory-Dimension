package cn.disy920.dimparallel_factory.factory.vein;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.FactoryRegistry;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.console.CreativeConsoleSnapshot;
import cn.disy920.dimparallel_factory.factory.travel.SpacetimeGear;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

public final class FactoryVeinMap {
    private FactoryVeinMap() {}
    public record Reset(String dimension,Optional<UUID> subject,int cell,long revision) implements CustomPacketPayload {
        public static final Type<Reset> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory","vein_reset"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Reset> CODEC=StreamCodec.of((b,p)->{
            b.writeUtf(p.dimension,256); b.writeOptional(p.subject,(buf,id)->buf.writeUUID(id)); b.writeVarInt(p.cell); b.writeLong(p.revision);
        },b->new Reset(b.readUtf(256),b.readOptional(buf->buf.readUUID()),b.readVarInt(),b.readLong()));
        @Override
        public Type<Reset> type() { return TYPE; }

        public void handle(ServerPlayer player) { new Request(dimension,subject,cell,Optional.empty()).handle(player,this); }
    }
    public record ResetState(State map,long revision,Map<Integer,Long> waits) implements CustomPacketPayload {
        public static final Type<ResetState> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory","vein_reset_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf,ResetState> CODEC=StreamCodec.of((b,p)->{
            State.CODEC.encode(b,p.map); b.writeLong(p.revision); b.writeMap(p.waits,(buf,k)->buf.writeByte(k),(buf,v)->buf.writeVarLong(v));
        },b->new ResetState(State.CODEC.decode(b),b.readLong(),b.readMap(buf->(int)buf.readUnsignedByte(),buf->buf.readVarLong())));
        @Override
        public Type<ResetState> type() { return TYPE; }
    }
    public record Request(String dimension, Optional<UUID> subject, int cell, Optional<FactoryVein> kind) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "vein_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of((b,p) -> {
            b.writeUtf(p.dimension,256); b.writeOptional(p.subject,(buf,id)->buf.writeUUID(id));
            b.writeVarInt(p.cell); b.writeOptional(p.kind,(buf,v)->buf.writeEnum(v));
        }, b -> new Request(b.readUtf(256), b.readOptional(buf->buf.readUUID()), b.readVarInt(), b.readOptional(buf->buf.readEnum(FactoryVein.class))));
        @Override
        public Type<Request> type() { return TYPE; }

        public void handle(ServerPlayer player) {
            handle(player,null);
        }

        private void handle(ServerPlayer player, Reset reset) {
            if (!DimensionTickCoordinator.serverFeaturesEnabled()) {
                return;
            }
            var service = FactoryRuntime.require(player.serverLevel().getServer());
            UUID manager = subject.orElse(player.getUUID());
            if (!player.isAlive()
                    || !SpacetimeGear.holdsUsableGear(player, false)
                    || subject.isPresent() && !CreativeConsoleSnapshot.canUse(player)
                    || service.ownerOf(dimension).isEmpty() || !service.canManage(dimension, manager)) {
                PacketDistributor.sendToPlayer(player,new State(dimension,Map.of(),false,"没有该工厂的矿脉管理权限"));
                return;
            }
            String message = "";
            if (reset!=null) {
                try {
                    var prior=service.veins(dimension).get(cell);
                    if (prior==null || service.veinRevision(dimension)!=reset.revision) {
                        throw new IllegalStateException("矿脉地图已更新，请重新选择");
                    }
                    if (service.firstMined(dimension,cell)<0) {
                        inspectLegacy(player,dimension,cell);
                    }
                    service.resetVein(dimension,manager,cell,reset.revision,System.currentTimeMillis());
                    message="已重置"+prior.label+"，返还 "+prior.cost+" 点";
                } catch (IllegalArgumentException | IllegalStateException | SecurityException e) { message=e.getMessage(); }
                catch (IOException e) { message="无法保存重置结果"; }
            } else if (kind.isPresent()) {
                FactoryVein vein = kind.get();
                try {
                    if (!vein.availableIn(player.serverLevel().getRecipeManager())) {
                        throw new IllegalArgumentException("服务器缺少该矿脉配方");
                    }
                    service.placeVein(dimension,manager,cell,vein);
                    message = "已设置" + vein.label;
                } catch (IllegalArgumentException | IllegalStateException | SecurityException e) {
                    message = e.getMessage();
                } catch (IOException e) { message = "存盘失败，点数未扣除"; }
            }
            var map=new State(dimension,service.veins(dimension),true,message);
            if (net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(player.connection,ResetState.TYPE.id())) {
                long now=System.currentTimeMillis();
                Map<Integer,Long> waits=new java.util.HashMap<>();
                service.mineTimes(dimension).forEach((k,t)->waits.put(k,t==0?0:Math.max(0,t+FactoryRegistry.VEIN_COOLDOWN-now)));
                PacketDistributor.sendToPlayer(player,new ResetState(map,service.veinRevision(dimension),waits));
            } else {
                PacketDistributor.sendToPlayer(player,map);
            }
        }
    }
    private static void inspectLegacy(ServerPlayer player,String dimension,int cell) {
        var server=player.serverLevel().getServer();
        var key=net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,ResourceLocation.parse(dimension));
        var loader=FactoryRuntime.loader(server);
        if (loader.isClosing(key)) {
            throw new IllegalStateException("工厂正在卸载，请稍后再试");
        }
        var level=loader.load(key).orElseThrow(()->new IllegalStateException("核对旧矿点需要加载工厂，当前加载名额已满"));
        var chunk=level.getChunk(FactoryVein.x(cell),FactoryVein.z(cell));
        // 可选附属模组通过公开接口访问计数时，也会执行旧版计数迁移。
        try {
            Class.forName("com.tom.createores.OreDataAttachment").getMethod("getData",net.minecraft.world.level.chunk.LevelChunk.class).invoke(null,chunk);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException("无法核对旧矿点的开采记录",e); }
    }
    public record State(String dimension, Map<Integer, FactoryVein> sites, boolean allowed, String message) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("dimparallel_factory","vein_map"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of((b,p)->{
            b.writeUtf(p.dimension,256); b.writeMap(p.sites,(buf,k)->buf.writeByte(k),(buf,v)->buf.writeEnum(v));
            b.writeBoolean(p.allowed); b.writeUtf(p.message);
        }, b -> new State(b.readUtf(256), b.readMap(buf->(int)buf.readUnsignedByte(),buf->buf.readEnum(FactoryVein.class)), b.readBoolean(), b.readUtf()));
        @Override
        public Type<State> type() { return TYPE; }
    }
}
