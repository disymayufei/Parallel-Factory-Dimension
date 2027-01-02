/*
 * Parallel Factory Dimension
 * 上游项目：minecraft-multicore-mod v1.7.0
 * https://github.com/miaotiao-lin/minecraft-multicore-mod/tree/v1.7.0
 * Copyright (c) 2026 MiaoTiao
 *
 * SPDX-License-Identifier: MIT AND GPL-3.0-only
 * 上游代码沿用 MIT 许可证；NeoForge 移植修改仅使用 GPL-3.0。
 * 原始授权及免责声明见 META-INF/MIT-LICENSE.txt。
 */

package cn.disy920.dimparallel_factory;

import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.core.BlockEntityProfile;
import cn.disy920.dimparallel_factory.core.CreateLogisticsRoutes;
import cn.disy920.dimparallel_factory.core.SableStepChanges;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.event.level.LevelEvent;
import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import cn.disy920.dimparallel_factory.factory.FactoryChunkPins;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.FactoryWorldBorder;
import cn.disy920.dimparallel_factory.factory.console.FactoryCommands;
import cn.disy920.dimparallel_factory.factory.performance.FactoryTickMonitor;
import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;
import cn.disy920.dimparallel_factory.factory.travel.FactoryTravel;
import cn.disy920.dimparallel_factory.factory.travel.SpacetimeGear;
import cn.disy920.dimparallel_factory.freight.*;
import cn.disy920.dimparallel_factory.item.BiomassCapsule;
import cn.disy920.dimparallel_factory.item.NozzleDecorationRing;

import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import java.io.IOException;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.neoforge.registries.DeferredItem;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import com.mojang.logging.LogUtils;

@Mod(ModIdentity.ID)
public final class DimParallelMod {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("dimparallel_factory");
    public static final DeferredItem<BiomassCapsule> BIOMASS_CAPSULE = ITEMS.register("biomass_capsule", BiomassCapsule::new);
    public static final DeferredItem<SpacetimeGear> SPACETIME_GEAR = ITEMS.register("spacetime_gear", () -> new SpacetimeGear());
    public static final DeferredItem<SpacetimeGear> CREATIVE_SPACETIME_GEAR = ITEMS.register("creative_spacetime_gear", () -> new SpacetimeGear(true));
    public static final DeferredItem<EntanglementChain> DIMENSIONAL_ENTANGLEMENT_CHAIN =
        ITEMS.register("dimensional_entanglement_chain", EntanglementChain::new);
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("dimparallel_factory");
    public static final DeferredBlock<FreightTerminal> SENDING_TERMINAL = BLOCKS.register("sending_terminal", () -> new FreightTerminal(true));
    public static final DeferredBlock<FreightTerminal> RECEIVING_TERMINAL = BLOCKS.register("receiving_terminal", () -> new FreightTerminal(false));
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "dimparallel_factory");
    // NeoForge 1.21.1 uses build(null) for block entities without a DataFixer schema.
    @SuppressWarnings("DataFlowIssue")
    public static final java.util.function.Supplier<BlockEntityType<TerminalEntity>> TERMINAL_ENTITY = ENTITIES.register("freight_terminal",
        () -> BlockEntityType.Builder.of(TerminalEntity::new, SENDING_TERMINAL.get(), RECEIVING_TERMINAL.get()).build(null));
    static {
        ITEMS.registerSimpleBlockItem(SENDING_TERMINAL);
        ITEMS.registerSimpleBlockItem(RECEIVING_TERMINAL);
    }
    private static final DeferredRegister<MapCodec<? extends ChunkGenerator>> GENERATORS =
        DeferredRegister.create(Registries.CHUNK_GENERATOR, "dimparallel_factory");
    static { GENERATORS.register("factory", () -> FactoryChunkGenerator.CODEC); }

    public DimParallelMod(IEventBus modBus) {
        var nozzleRing = ModList.get().isLoaded("createpropulsion")
            ? ITEMS.register("nozzle_decoration_ring", NozzleDecorationRing::new) : null;
        ModIdentity.addLegacyAliases(ITEMS);
        ModIdentity.addLegacyAliases(BLOCKS);
        ModIdentity.addLegacyAliases(ENTITIES);
        ModIdentity.addLegacyAliases(GENERATORS);
        modBus.addListener((net.neoforged.neoforge.common.world.chunk.RegisterTicketControllersEvent e) ->
            e.register(FactoryChunkPins.TICKETS));
        BLOCKS.register(modBus);
        ENTITIES.register(modBus);
        modBus.addListener((net.neoforged.neoforge.event.AddPackFindersEvent event) -> {
            if (ModList.get().isLoaded("create")) {
                event.addPackFinders(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "resourcepacks/create_terminals"),
                    net.minecraft.server.packs.PackType.CLIENT_RESOURCES, net.minecraft.network.chat.Component.literal("Create terminal materials"),
                    net.minecraft.server.packs.repository.PackSource.BUILT_IN, true, net.minecraft.server.packs.repository.Pack.Position.TOP);
            }
        });
        modBus.addListener((RegisterCapabilitiesEvent event) -> event.registerBlockEntity(Capabilities.ItemHandler.BLOCK,
            TERMINAL_ENTITY.get(), (terminal, side) -> side == null || side == terminal.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING)
                ? terminal : null));
        ITEMS.register(modBus);
        modBus.addListener((net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
                if (nozzleRing != null) {
                    event.accept(nozzleRing.get());
                }
                event.accept(SPACETIME_GEAR.get());
                event.accept(BIOMASS_CAPSULE.get());
                event.accept(CREATIVE_SPACETIME_GEAR.get());
                event.accept(DIMENSIONAL_ENTANGLEMENT_CHAIN.get());
                event.accept(SENDING_TERMINAL.get());
                event.accept(RECEIVING_TERMINAL.get());
            }
        });
        GENERATORS.register(modBus);
        DimParallelConfig.load(FMLPaths.CONFIGDIR.get());
        DimensionTickCoordinator.setC2meThreadingGuardLoaded(ModList.get().isLoaded("c2me_fixes_general_threading_issues"));
        NeoForge.EVENT_BUS.register(this);
        if (ModList.get().isLoaded("create")) {
            NeoForge.EVENT_BUS.register(new cn.disy920.dimparallel_factory.logistics.CreateOrders());
            NeoForge.EVENT_BUS.register(new cn.disy920.dimparallel_factory.factory.permission.CreateWrenchProtection());
        }
        NeoForge.EVENT_BUS.register(new FactoryProtection());
        NeoForge.EVENT_BUS.register(BiomassCapsule.class);
        NeoForge.EVENT_BUS.addListener(FactoryTravel::rememberDeparture);
        NeoForge.EVENT_BUS.register(new FreightEvents());
        NeoForge.EVENT_BUS.register(new FactoryWorldBorder());
        NeoForge.EVENT_BUS.register(new FactoryTickMonitor());
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        FactoryCommands.register(event.getDispatcher());
        BlockEntityProfile.register(event.getDispatcher());
        FreightEvents.register(event.getDispatcher());
    }

    @SubscribeEvent
    public void onServerAboutToStart(ServerAboutToStartEvent event) {
        DimensionTickCoordinator.configureServer(event.getServer().isDedicatedServer());
        if (!DimensionTickCoordinator.serverFeaturesEnabled()) {
            return;
        }
        try {
            FactoryRuntime.start(event.getServer());
        } catch (IOException e) {
            throw new IllegalStateException("Cannot safely load factory data", e);
        }
        try {
            FreightNetwork.start(event.getServer());
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().error("Freight storage could not be loaded. Terminal I/O is disabled for this session.", e);
        }
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        if (!DimensionTickCoordinator.serverFeaturesEnabled()) {
            return;
        }
        try {
            cn.disy920.dimparallel_factory.factory.FactoryPhysicsPolicy.start(event.getServer());
            FactoryRuntime.activate(event.getServer());
            IndependentFactories.start(event.getServer());
        } catch (IOException e) {
            throw new IllegalStateException("Cannot safely restore factory dimensions", e);
        }
    }

    @SubscribeEvent
    public void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            CreateLogisticsRoutes.LOADED.unload(level);
        }
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public void onPhysicsSwitch(ServerTickEvent.Pre event) {
        cn.disy920.dimparallel_factory.factory.FactoryPhysicsPolicy.applyPending(event.getServer());
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        BlockEntityProfile.finishTick(event.getServer());
        SableStepChanges.finishWorldEffects(event.getServer());
        if (!DimensionTickCoordinator.serverFeaturesEnabled()) {
            return;
        }
        SpacetimeGear.finishTrips(event.getServer());
        var freight = FreightNetwork.get(event.getServer());
        if (freight != null) {
            freight.tick();
        }
        try {
            FactoryRuntime.loader(event.getServer()).unloadIdleFactories();
        } catch (IOException | RuntimeException error) {
            LogUtils.getLogger().error("Factory idle-unload failed", error);
        }
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        IndependentFactories.stop(event.getServer());
        if (DimensionTickCoordinator.serverFeaturesEnabled()) {
            FactoryRuntime.restoreClosingForStop(event.getServer());
        }
    }

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        cn.disy920.dimparallel_factory.factory.FactoryPhysicsPolicy.stop(event.getServer());
        BlockEntityProfile.clear(event.getServer());
        SableStepChanges.forgetServer(event.getServer());
        SpacetimeGear.clearTrips();
        FactoryTickMonitor.forgetServer(event.getServer());
        FreightNetwork.stop(event.getServer());
        FactoryRuntime.stop(event.getServer());
        DimensionTickCoordinator.shutdown();
    }
}
