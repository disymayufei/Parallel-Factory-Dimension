package cn.disy920.dimparallel_factory.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

// Single-target markers prevent Mixin from resolving all absent optional dependencies on each load.
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData", remap = false)
abstract class SharedSablePhysicsTableMixin {}

@Pseudo
@Mixin(targets = "dev.eriksonn.aeronautics.api.levitite_blend_crystallization.LevititeCrystallizerManager", remap = false)
abstract class SharedLevititeCrystallizerManagerTableMixin {}

@Pseudo
@Mixin(targets = "squeek.appleskin.network.SyncHandler", remap = false)
abstract class SharedSyncHandlerTableMixin {}

@Pseudo
@Mixin(targets = "org.sinytra.fabric.transfer_api.TransferApiNeoCompat", remap = false)
abstract class SharedTransferApiNeoCompatTableMixin {}

@Pseudo
@Mixin(targets = "net.pinkcats.createlazytick.helper.RecipeCacheTool", remap = false)
abstract class SharedRecipeCacheToolTableMixin {}

@Pseudo
@Mixin(targets = "dev.example.createfurnitureseats.SableSeatBridge", remap = false)
abstract class SharedSableSeatBridgeTableMixin {}

@Pseudo
@Mixin(targets = "mrbysco.constructionstick.basics.StickUtil", remap = false)
abstract class SharedStickUtilTableMixin {}

@Pseudo
@Mixin(targets = "com.hlysine.create_connected.content.redstonelinkwildcard.LinkWildcardNetworkHandler", remap = false)
abstract class SharedLinkWildcardNetworkHandlerTableMixin {}

@Pseudo
@Mixin(targets = "dev.xkmc.l2tabs.compat.common.CuriosEventHandler", remap = false)
abstract class SharedTabsCuriosEventHandlerTableMixin {}

@Pseudo
@Mixin(targets = "malte0811.ferritecore.impl.BlockStateCacheImpl", remap = false)
abstract class SharedBlockStateCacheImplTableMixin {}

@Pseudo
@Mixin(targets = "com.verr1.synaxis.foundation.input.tweak.TweakControllerServerRecorder", remap = false)
abstract class SharedTweakControllerServerRecorderTableMixin {}

@Pseudo
@Mixin(targets = "net.sprocketgames.create_aeronautics_automated_logistics.cargo.CargoStorageRootResolver", remap = false)
abstract class SharedCargoStorageRootResolverTableMixin {}

@Pseudo
@Mixin(targets = "net.sprocketgames.create_aeronautics_automated_logistics.cargo.CustomCargoEndpointSupport", remap = false)
abstract class SharedCustomCargoEndpointSupportTableMixin {}

@Pseudo
@Mixin(targets = "net.sprocketgames.create_aeronautics_automated_logistics.service.ShipRecoveryService$StoredShipScanCacheHolder", remap = false)
abstract class SharedShipRecoveryService$StoredShipScanCacheHolderTableMixin {}

@Pseudo
@Mixin(targets = "com.enxv.aeronauticsstructuretool.toolgun.constraint.ConstraintRuntimeRepository", remap = false)
abstract class SharedConstraintRuntimeRepositoryTableMixin {}

@Pseudo
@Mixin(targets = {
    "com.enxv.aeronauticsstructuretool.toolgun.constraint.lifecycle.ConstraintLifecycleManager",
    "com.enxv.aeronauticsstructuretool.toolgun.constraint.lifecycle.ConstraintChunkLifecycleMonitor"
}, remap = false)
abstract class SharedConstraintLifecycleTableMixin {}

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.blocks.redstone_magnet.MagnetMap", remap = false)
abstract class SharedSimulatedMagnetTableMixin {}

@Pseudo
@Mixin(targets = "com.enxv.aeronauticsstructuretool.toolgun.weld.PendingWeldMoveTracker", remap = false)
abstract class SharedPendingWeldMoveTrackerTableMixin {}

@Pseudo
@Mixin(targets = "com.enxv.aeronauticsstructuretool.printer.PortableStructurePrinterPlacementGate", remap = false)
abstract class SharedPortableStructurePrinterPlacementGateTableMixin {}

@Pseudo
@Mixin(targets = "com.enxv.aeronauticsstructuretool.vehicle.storage.StoredVehicleIndex", remap = false)
abstract class SharedStoredVehicleIndexTableMixin {}

@Pseudo
@Mixin(targets = "io.github.mortuusars.exposure.server.CameraInstances", remap = false)
abstract class SharedCameraInstancesTableMixin {}

@Pseudo
@Mixin(targets = "dev.shadowsoffire.placebo.util.PlaceboTaskQueue$Impl", remap = false)
abstract class SharedPlaceboTaskQueue$ImplTableMixin {}

@Pseudo
@Mixin(targets = "com.bmt.kaleidoscope_end.event.EventHandler", remap = false)
abstract class SharedEndEventHandlerTableMixin {}

@Pseudo
@Mixin(targets = "com.github.ysbbbbbb.kaleidoscopedoll.event.PhantomSpawnEvent", remap = false)
abstract class SharedPhantomSpawnEventTableMixin {}

@Pseudo
@Mixin(targets = "plus.dragons.createdragonsplus.integration.simulated.common.fluids.tank.FragileFluidTankImpactDispatcher", remap = false)
abstract class SharedFragileFluidTankImpactDispatcherTableMixin {}

@Pseudo
@Mixin(targets = "com.hlysine.create_power_loader.content.ChunkLoadManager", remap = false)
abstract class SharedChunkLoadManagerTableMixin {}

@Pseudo
@Mixin(targets = "com.jesz.createdieselgenerators.events.GameEvents", remap = false)
abstract class SharedGameEventsTableMixin {}

@Pseudo
@Mixin(targets = "com.yision.fluidlogistics.content.fluids.fluidPump.FluidPumpNetworkUpdater", remap = false)
abstract class SharedFluidPumpNetworkUpdaterTableMixin {}

@Pseudo
@Mixin(targets = "com.bmt.kaleidoscope_chinesefood.event.FoodEventHandler", remap = false)
abstract class SharedFoodEventHandlerTableMixin {}

@Pseudo
@Mixin(targets = "com.bmt.kaleidoscope_compat.event.PhantomScarecrowHandler", remap = false)
abstract class SharedPhantomScarecrowHandlerTableMixin {}

@Pseudo
@Mixin(targets = "com.bmt.kaleidoscope_world_liquor.event.DollInteractionEvents", remap = false)
abstract class SharedDollInteractionEventsTableMixin {}

@Pseudo
@Mixin(targets = "com.bmt.kaleidoscope_world_liquor.event.SoundEvents", remap = false)
abstract class SharedSoundEventsTableMixin {}

@Pseudo
@Mixin(targets = "com.lothrazar.simpletomb.event.PlayerTombEvents", remap = false)
abstract class SharedPlayerTombEventsTableMixin {}

@Pseudo
@Mixin(targets = "net.levelsfr.createadvancedoptimization.optimization.processing.ProcessingMemoizationService", remap = false)
abstract class SharedProcessingMemoizationServiceTableMixin {}

@Pseudo
@Mixin(targets = "dan200.computercraft.shared.util.TickScheduler", remap = false)
abstract class SharedTickSchedulerTableMixin {}

@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbchunks.PlayerNotifier", remap = false)
abstract class SharedPlayerNotifierTableMixin {}

@Pseudo
@Mixin(targets = "noobanidus.mods.lootr.common.api.data.NewTickingData", remap = false)
abstract class SharedNewTickingDataTableMixin {}

@Pseudo
@Mixin(targets = "com.kreidev.cmpackagecouriers.CourierTarget", remap = false)
abstract class SharedCourierTargetTableMixin {}

@Pseudo
@Mixin(targets = "dan200.computercraft.shared.peripheral.monitor.MonitorWatcher", remap = false)
abstract class SharedMonitorWatcherTableMixin {}

@Pseudo
@Mixin(targets = "com.mastermarisa.maid_restaurant.event.MaidTracker", remap = false)
abstract class SharedMaidTrackerTableMixin {}

@Pseudo
@Mixin(targets = "alabaster.hearthandharvest.common.event.CleaverEvents", remap = false)
abstract class SharedCleaverEventsTableMixin {}

@Pseudo
@Mixin(targets = "dev.xkmc.l2damagetracker.contents.attack.AttackEventHandler", remap = false)
abstract class SharedAttackEventHandlerTableMixin {}

@Pseudo
@Mixin(targets = "einstein.usefulslime.util.BounceHandler", remap = false)
abstract class SharedBounceHandlerTableMixin {}

@Pseudo
@Mixin(targets = "einstein.usefulslime.UsefulSlime", remap = false)
abstract class SharedUsefulSlimeTableMixin {}

@Pseudo
@Mixin(targets = "com.whisent.powerful_dummy.dps.DpsTracker", remap = false)
abstract class SharedDpsTrackerTableMixin {}

@Pseudo
@Mixin(targets = "io.redspace.ironsjewelry.utils.DamageHelper", remap = false)
abstract class SharedDamageHelperTableMixin {}

@Pseudo
@Mixin(targets = "rbasamoyai.escalated.advancements.WalkwayTravelTracker", remap = false)
abstract class SharedWalkwayTravelTrackerTableMixin {}

@Pseudo
@Mixin(targets = "io.github.nbcss.createfactorycontroller.content.promise.PromiseCounts", remap = false)
abstract class SharedPromiseCountsTableMixin {}

@Pseudo
@Mixin(targets = "com.mred231.aeroworks.content.gyroscope.GyroscopeController", remap = false)
abstract class SharedGyroscopeControllerTableMixin {}

@Pseudo
@Mixin(targets = "dev.khloeleclair.create.additionallogistics.common.content.kinetics.lazy.base.AbstractLowEntityKineticBlockEntity", remap = false)
abstract class SharedAbstractLowEntityKineticBlockEntityTableMixin {}

@Pseudo
@Mixin(targets = "net.liukrast.deployer.lib.logistics.packagerLink.LogisticsGenericManager", remap = false)
abstract class SharedLogisticsGenericManagerTableMixin {}

@Pseudo
@Mixin(targets = "net.fxnt.fxntstorage.backpack.upgrade.jetpack.JetpackManager", remap = false)
abstract class SharedJetpackManagerTableMixin {}

@Pseudo
@Mixin(targets = "net.fxnt.fxntstorage.util.EventHandler", remap = false)
abstract class SharedEventHandlerTableMixin {}

@Pseudo
@Mixin(targets = "dev.rew1nd.sableschematicapi.survival.BlueprintBlockCostRules", remap = false)
abstract class SharedBlueprintBlockCostRulesTableMixin {}

@Pseudo
@Mixin(targets = "top.theillusivec4.curios.common.event.CuriosEventHandler", remap = false)
abstract class SharedCuriosEventHandlerTableMixin {}

@Pseudo
@Mixin(targets = "com.github.tartaricacid.touhoulittlemaid.compat.extracontainer.MaidContainerCache", remap = false)
abstract class SharedMaidContainerCacheTableMixin {}

@Pseudo
@Mixin(targets = "com.pedrorok.hypertube.core.travel.TravelManager", remap = false)
abstract class SharedTravelManagerTableMixin {}
