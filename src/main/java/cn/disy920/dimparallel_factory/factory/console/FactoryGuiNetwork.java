package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.factory.FactoryChunkPins;
import cn.disy920.dimparallel_factory.factory.performance.FactoryHeatSnapshot;
import cn.disy920.dimparallel_factory.factory.performance.FactoryLoadReport;
import cn.disy920.dimparallel_factory.factory.travel.GearTripStatus;
import cn.disy920.dimparallel_factory.factory.vein.FactoryVeinMap;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@SuppressWarnings("removal")
@EventBusSubscriber(modid = "dimparallel_factory", bus = EventBusSubscriber.Bus.MOD)
public final class FactoryGuiNetwork {
    private FactoryGuiNetwork() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var admin = event.registrar("1").optional();
        admin.playToServer(FactoryLoadReport.Request.TYPE,FactoryLoadReport.Request.CODEC,
            (p,c) -> p.handle((net.minecraft.server.level.ServerPlayer)c.player()));
        admin.playToClient(FactoryLoadReport.TYPE,FactoryLoadReport.CODEC,(p,c) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                cn.disy920.dimparallel_factory.client.FactoryLoadScreen.receive(p);
            }
        });
        admin.playToServer(AddPlayerFactory.TYPE, AddPlayerFactory.CODEC,
            (p,c) -> p.handle((net.minecraft.server.level.ServerPlayer)c.player()));
        admin.playToServer(FactoryChunkPins.Area.TYPE,FactoryChunkPins.Area.CODEC,
            (p,c)->p.request().handle((net.minecraft.server.level.ServerPlayer)c.player(),p.end()));
        admin.playToServer(FactoryChunkPins.Request.TYPE,FactoryChunkPins.Request.CODEC,
            (p,c)->p.handle((net.minecraft.server.level.ServerPlayer)c.player()));
        admin.playToClient(FactoryChunkPins.State.TYPE,FactoryChunkPins.State.CODEC,(p,c)->{
            if (FMLEnvironment.dist == Dist.CLIENT) {
                cn.disy920.dimparallel_factory.client.FactoryVeinScreen.receivePins(p);
            }
        });
        if (net.neoforged.fml.ModList.get().isLoaded("createoreexcavation")) {
            admin.playToServer(FactoryVeinMap.Reset.TYPE,FactoryVeinMap.Reset.CODEC,
                (p,c)->p.handle((net.minecraft.server.level.ServerPlayer)c.player()));
            admin.playToClient(FactoryVeinMap.ResetState.TYPE,FactoryVeinMap.ResetState.CODEC,(p,c)->{
                if (FMLEnvironment.dist==Dist.CLIENT) {
                    cn.disy920.dimparallel_factory.client.FactoryVeinScreen.receiveReset(p);
                }
            });
            admin.playToServer(FactoryVeinMap.Request.TYPE, FactoryVeinMap.Request.CODEC,
                (p,c) -> p.handle((net.minecraft.server.level.ServerPlayer)c.player()));
            admin.playToClient(FactoryVeinMap.State.TYPE, FactoryVeinMap.State.CODEC, (p,c) -> {
                if (FMLEnvironment.dist == Dist.CLIENT) {
                    cn.disy920.dimparallel_factory.client.FactoryVeinScreen.receive(p);
                }
            });
        }
        admin.playToClient(FactoryHeatSnapshot.TYPE, FactoryHeatSnapshot.CODEC, (p,c) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                cn.disy920.dimparallel_factory.client.FactoryConsoleScreen.receiveHeat(p);
            }
        });
        admin.playToServer(AdminRequest.TYPE, AdminRequest.CODEC,
            (p, c) -> p.handle((net.minecraft.server.level.ServerPlayer)c.player()));
        admin.playToClient(AdminReply.TYPE, AdminReply.CODEC, (p, c) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                cn.disy920.dimparallel_factory.client.FactoryConsoleScreen.receiveAdmin(p);
            }
        });
        admin.playToClient(FactoryPlayerSearch.TYPE, FactoryPlayerSearch.CODEC, (p, c) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                cn.disy920.dimparallel_factory.client.CreativeGearScreen.receiveSearch(p);
            }
        });
        event.registrar("1").optional().playToClient(FactoryChunkCount.TYPE, FactoryChunkCount.CODEC,
            (payload, context) -> {
                if (FMLEnvironment.dist == Dist.CLIENT) {
                    cn.disy920.dimparallel_factory.client.CreativeGearScreen.receiveDetail(payload);
                }
            });
        event.registrar("1").optional().playToClient(LoadedFactorySnapshot.TYPE, LoadedFactorySnapshot.CODEC,
            (payload, context) -> {
                if (FMLEnvironment.dist == Dist.CLIENT) {
                    cn.disy920.dimparallel_factory.client.CreativeGearScreen.receiveLoaded(payload);
                }
            });
        event.registrar("1").optional().playToClient(CreativeConsoleSnapshot.TYPE, CreativeConsoleSnapshot.CODEC,
            (payload, context) -> {
                if (FMLEnvironment.dist == Dist.CLIENT) {
                    cn.disy920.dimparallel_factory.client.CreativeGearScreen.receive(payload);
                }
            });
        event.registrar("1").optional().playToServer(FactoryInviteRequest.TYPE, FactoryInviteRequest.CODEC,
            (payload, context) -> payload.handle((net.minecraft.server.level.ServerPlayer) context.player()));
        event.registrar("1").optional().playToClient(FactoryInbox.TYPE, FactoryInbox.CODEC,
            (payload, context) -> {
                if (FMLEnvironment.dist == Dist.CLIENT) {
                    cn.disy920.dimparallel_factory.client.FactoryConsoleScreen.receiveInbox(payload);
                }
            });
        event.registrar("1").optional().playToServer(ConsoleRequest.TYPE, ConsoleRequest.CODEC,
            (payload, context) -> FactoryConsole.handle((net.minecraft.server.level.ServerPlayer) context.player(),payload));
        event.registrar("1").optional().playToClient(ConsoleSnapshot.TYPE, ConsoleSnapshot.CODEC,
            (payload, context) -> {
                if (FMLEnvironment.dist == Dist.CLIENT) {
                    cn.disy920.dimparallel_factory.client.FactoryConsoleScreen.receive(payload);
                }
            });
        event.registrar("1").optional().playToClient(FactoryGroupSnapshot.TYPE, FactoryGroupSnapshot.CODEC,
            (payload, context) -> {
                if (FMLEnvironment.dist == Dist.CLIENT) {
                    cn.disy920.dimparallel_factory.client.FactoryGroupScreen.open(payload);
                }
            });
        event.registrar("1").optional().playToClient(FactoryGuiSnapshot.TYPE, FactoryGuiSnapshot.CODEC,
            (payload, context) -> {
                if (FMLEnvironment.dist == Dist.CLIENT) {
                    cn.disy920.dimparallel_factory.client.FactoryGuiClient.open(payload);
                }
            });
        event.registrar("1").optional().playToClient(GearTripStatus.TYPE, GearTripStatus.CODEC,
            (payload, context) -> {
                if (FMLEnvironment.dist == Dist.CLIENT) {
                    cn.disy920.dimparallel_factory.client.SpacetimeGearOverlay.status(payload);
                }
            });
    }
}
