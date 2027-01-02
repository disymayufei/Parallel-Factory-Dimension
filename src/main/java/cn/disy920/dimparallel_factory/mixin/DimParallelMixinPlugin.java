/*
 * Parallel Factory Dimension
 * 上游项目：minecraft-multicore-mod v1.7.0
 * https://github.com/miaotiao-lin/minecraft-multicore-mod/tree/v1.7.0
 * Copyright (c) 2026 MiaoTiao
 *
 * SPDX-License-Identifier: MIT
 * 本上游文件使用 MIT 许可证。
 * 原始授权及免责声明见 META-INF/MIT-LICENSE.txt。
 */

package cn.disy920.dimparallel_factory.mixin;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.jetbrains.annotations.Nullable;

/** 按运行环境应用 Sable 的客户端动画和 Rapier 物理兼容补丁。 */
public final class DimParallelMixinPlugin implements IMixinConfigPlugin {
	@Override
	public void onLoad(final String mixinPackage) {
	}

	@Override
	public @Nullable String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(final String targetClassName, final String mixinClassName) {
        // Preserve snapshot support for already issued debits. Only start new
        // batches with the tested vanilla Create or CreateLazyTick funnel path.
        if (mixinClassName.endsWith(".CreateFreightPassMixin")
                && LoadingModList.get().getModFileById("createlazytick") != null
                && !matchesVersion("createlazytick", Set.of("2.7.29-hotspot.3-6.0.10"))) {
            return false;
        }
        if (mixinClassName.endsWith(".KineticNetworkUpdateMixin") || mixinClassName.endsWith(".KineticPendingLevelAccessor")) {
            return matchesVersion("createadditionallogistics", Set.of("1.4.5"));
        }
        if (mixinClassName.endsWith(".InventoryBridgeRecursionMixin")) {
            return matchesVersion("create_connected", Set.of("1.3.3-mc1.21.1"));
        }
        if (mixinClassName.endsWith(".FilmPrinterPreviewMixin") || mixinClassName.endsWith(".FilmItemSourceMixin")
                || mixinClassName.endsWith(".FilmMaterialBudgetMixin") || mixinClassName.endsWith(".FilmBudgetLineMixin")) {
            return matchesVersion("sable_schematic_api", Set.of("1.0.1"))
                && matchesVersion("create_connected", Set.of("1.3.3-mc1.21.1"));
        }
        if (mixinClassName.endsWith(".SharedBioTechDeathTableMixin")
                || mixinClassName.endsWith(".SharedBioTechSurgeryTableMixin")) {
            return matchesVersion("create_biotech", Set.of("2.2.1.1"));
        }
        if (mixinClassName.endsWith(".LazyClockTargetAccessor") || mixinClassName.endsWith(".LazyClockQueueMixin")
                || mixinClassName.endsWith(".LazyClockSyncMixin")) {
            return matchesVersion("createlazytick", Set.of("2.7.29-hotspot.3-6.0.10"));
        }
        if (mixinClassName.endsWith(".PolymorphRecipeContextMixin")
                || mixinClassName.endsWith(".PolymorphFailedTickerMixin")) {
            return matchesVersion("polymorph", Set.of("1.1.0+1.21.1"));
        }
        if (mixinClassName.endsWith(".FtbForceLoadedChunksMixin")) {
            return matchesVersion("ftbchunks", Set.of("2101.1.22"));
        }
        if (mixinClassName.endsWith(".FactorySynaxisAssemblyMixin")) {
            return matchesVersion("sable", Set.of("2.0.6")) && matchesVersion("synaxis", Set.of("1.5.0"));
        }
        if (mixinClassName.endsWith(".SableBetterTpsTrackingMixin") || mixinClassName.endsWith(".SableBetterTpsPurgeMixin")
                || mixinClassName.endsWith(".SableBetterTpsJournalMixin")) {
            if (mixinClassName.endsWith(".SableBetterTpsJournalMixin") && java.io.File.separatorChar != '\\') {
                return false;
            }
            return matchesVersion("sable", Set.of("2.0.6"))
                && matchesVersion("sablebettertps", Set.of("1.0.1.0", "1.0.1.0-solver-test.2"));
        }
        if (mixinClassName.endsWith(".SableToolgunAccessMixin") || mixinClassName.endsWith(".SableToolgunStateAccessor")
                || mixinClassName.endsWith(".SableToolgunEntriesMixin") || mixinClassName.endsWith(".SableToolgunSourceAccessor")) {
            return matchesVersion("sable", Set.of("2.0.6")) && matchesVersion("create_aeronautics_toolgun", Set.of("0.3.6"));
        }
        if (mixinClassName.endsWith(".SablePhotomancyAccessMixin") || mixinClassName.endsWith(".SablePhotomancyWorldMixin")
                || mixinClassName.endsWith(".SharedPhotomancyTableMixin") || mixinClassName.endsWith(".SharedProjectorScanTableMixin")
                || mixinClassName.endsWith(".SharedProjectorRevealTableMixin")) {
            return matchesVersion("sable", Set.of("2.0.6")) && matchesVersion("sable_schematic_api", Set.of("1.0.1"));
        }
        if (mixinClassName.endsWith(".SableCleanupAccessMixin") || mixinClassName.endsWith(".SableCleanupPendingMixin")) {
            return matchesVersion("sable", Set.of("2.0.6")) && matchesVersion("sablecleanup", Set.of("0.3.0"));
        }
        if (mixinClassName.endsWith(".SableSynaxisAccessMixin")) {
            return matchesVersion("sable", Set.of("2.0.6")) && matchesVersion("synaxis", Set.of("1.5.0"));
        }
        if (mixinClassName.endsWith(".SableShipRecoveryMixin")) {
            return matchesVersion("sable", Set.of("2.0.6")) && matchesVersion("create_aeronautics_automated_logistics", Set.of("0.4.5"));
        }
        if (mixinClassName.endsWith(".SableStaffSyncMixin") || mixinClassName.endsWith(".SharedSimulatedDiagramTableMixin")
                || mixinClassName.endsWith(".SimulatedHandlePacketMixin")) {
            return matchesVersion("sable", Set.of("2.0.6")) && matchesVersion("simulated", Set.of("1.3.2"));
        }
        if (addonCollision(targetClassName, mixinClassName)) {
            return matchesVersion("sable", Set.of("2.0.6")) && (mixinClassName.endsWith(".SableShellCollisionMixin")
                ? matchesVersion("createbigcannons", Set.of("5.11.6", "5.11.7"))
                : matchesVersion("escalated", Set.of("1.3.1")));
        }
        String optional = switch (mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1)) {
            case "CreateFreightPassMixin", "CreateFreightBeltAccessor", "CreateFreightFunnelMixin",
                 "CreateFreightInsertMixin", "CreateFreightTransportMixin", "CreateFreightSnapshotMixin",
                 "CreateDrillScratchMixin", "CreateExtendoDamageMixin", "CreateWrenchProtectionMixin",
                 "CreateWrenchableDropsMixin", "CreateWrenchStackMixin" -> "create";
            case "C6cAssemblyMixin", "C6cDropMixin" -> "c6c";
            case "SharedTransferApiNeoCompatTableMixin" -> "fabric_transfer_api_v1";
            case "SharedRecipeCacheToolTableMixin" -> "createlazytick";
            case "SharedSableSeatBridgeTableMixin" -> "createfurnitureseats";
            case "SharedStickUtilTableMixin" -> "constructionstick";
            case "SharedLinkWildcardNetworkHandlerTableMixin" -> "create_connected";
            case "SharedTabsCuriosEventHandlerTableMixin" -> "l2tabs";
            case "SharedBlockStateCacheImplTableMixin" -> "ferritecore";
            case "SharedTweakControllerServerRecorderTableMixin" -> "synaxis";
            case "SharedCargoStorageRootResolverTableMixin" -> "create_aeronautics_automated_logistics";
            case "SharedCustomCargoEndpointSupportTableMixin" -> "create_aeronautics_automated_logistics";
            case "SharedShipRecoveryService$StoredShipScanCacheHolderTableMixin" -> "create_aeronautics_automated_logistics";
            case "SharedConstraintRuntimeRepositoryTableMixin", "SharedConstraintLifecycleTableMixin" -> "create_aeronautics_toolgun";
            case "SharedPendingWeldMoveTrackerTableMixin" -> "create_aeronautics_toolgun";
            case "SharedPortableStructurePrinterPlacementGateTableMixin" -> "create_aeronautics_toolgun";
            case "SharedStoredVehicleIndexTableMixin" -> "create_aeronautics_toolgun";
            case "SharedCameraInstancesTableMixin" -> "exposure";
            case "SharedPlaceboTaskQueue$ImplTableMixin" -> "placebo";
            case "SharedEndEventHandlerTableMixin" -> "kaleidoscope_end";
            case "SharedPhantomSpawnEventTableMixin" -> "kaleidoscope_doll";
            case "LazyCrafterLookupMixin" -> "createlazytick";
            case "PatternSchematicPrinterMixin", "PatternSchematicInstancesMixin" -> "create_pattern_schematics";
            case "HotbathFishingMixin" -> "hotbath";
            case "WarashiTrackerMixin" -> "serverwarashi";
            case "KitchenRecipesMixin" -> "create_central_kitchen";
            case "BakeriesTemperatureMixin" -> "bakeries";
            case "FurnitureRequestMixin" -> "immersive_furniture";
            case "NetMusicSongsMixin" -> "netmusic";
            case "ModernFixBatDateMixin" -> "modernfix";
            case "RailwayFlagsMixin" -> "railways";
            case "SableCreatorMixin", "SableCreatorConsumeMixin" -> "sablecleanup";
            case "SableMassCacheMixin", "SableInertiaMixin", "SableFloatingBlockMixin", "SableReactionWheelMixin",
                 "SableMathMixin", "SharedSablePhysicsTableMixin", "SableStepScopeMixin", "SableRapierWakeMixin",
                 "SableAssemblyBoundsMixin", "SableBoundsAccessor",
                 "SableMaterialTableMixin", "SableMaterialReloadMixin", "SablePlotTrackingMixin" -> "sable";
            case "PropulsionRelayMixin" -> "createpropulsion";
            case "CarpetSpawnReporterMixin", "CarpetSpawnHooksMixin", "CarpetProfilerMixin" -> "carpet";
            case "SharedLevititeCrystallizerManagerTableMixin" -> "aeronautics";
            case "SharedSyncHandlerTableMixin" -> "appleskin";
            case "SharedFragileFluidTankImpactDispatcherTableMixin" -> "create_dragons_plus";
            case "SharedChunkLoadManagerTableMixin" -> "create_power_loader";
            case "SharedGameEventsTableMixin" -> "createdieselgenerators";
            case "SharedFluidPumpNetworkUpdaterTableMixin" -> "fluidlogistics";
            case "SharedFoodEventHandlerTableMixin" -> "kaleidoscope_chinesefood";
            case "SharedPhantomScarecrowHandlerTableMixin" -> "kaleidoscope_compat";
            case "SharedDollInteractionEventsTableMixin" -> "kaleidoscope_world_liquor";
            case "SharedSoundEventsTableMixin" -> "kaleidoscope_world_liquor";
            case "SharedPlayerTombEventsTableMixin" -> "simpletomb";
            case "SharedProcessingMemoizationServiceTableMixin" -> "createadvancedoptimization";
            case "SharedTickSchedulerTableMixin" -> "computercraft";
            case "SharedPlayerNotifierTableMixin" -> "ftbchunks";
            case "SharedNewTickingDataTableMixin" -> "lootr";
            case "SharedCourierTargetTableMixin" -> "cmpackagecouriers";
            case "SharedMonitorWatcherTableMixin" -> "computercraft";
            case "SharedMaidTrackerTableMixin" -> "maid_restaurant";
            case "SharedCleaverEventsTableMixin" -> "hearthandharvest";
            case "SharedAttackEventHandlerTableMixin" -> "l2damagetracker";
            case "SharedBounceHandlerTableMixin" -> "usefulslime";
            case "SharedUsefulSlimeTableMixin" -> "usefulslime";
            case "SharedDpsTrackerTableMixin" -> "powerful_dummy";
            case "SharedDamageHelperTableMixin" -> "irons_jewelry";
            case "SharedWalkwayTravelTrackerTableMixin" -> "escalated";
            case "SharedPromiseCountsTableMixin" -> "createfactorycontroller";
            case "SharedGyroscopeControllerTableMixin" -> "aeroworks";
            case "SharedAbstractLowEntityKineticBlockEntityTableMixin" -> "createadditionallogistics";
            case "SharedLogisticsGenericManagerTableMixin" -> "deployer";
            case "SharedJetpackManagerTableMixin" -> "fxntstorage";
            case "SharedEventHandlerTableMixin" -> "fxntstorage";
            case "SharedBlueprintBlockCostRulesTableMixin" -> "sable_schematic_api";
            case "SharedCuriosEventHandlerTableMixin" -> "curios";
            case "SharedMaidContainerCacheTableMixin" -> "touhou_little_maid";
            case "SharedTravelManagerTableMixin" -> "create_hypertube";
            case "CuriosMaskMixin" -> "curios";
            case "OffroadCursorMixin", "OffroadForcesMixin" -> "offroad";
            case "TracksForcesMixin" -> "tracks";
            case "SimulatedCursorMixin", "SimulatedAssemblyScratchMixin", "SharedSimulatedMagnetTableMixin",
                 "SimulatedMagnetParticlesMixin", "SimulatedMagnetScratchMixin" -> "simulated";
            case "AeronauticsCrystalMixin", "AeronauticsScratchMixin" -> "aeronautics";
            case "PowerLoaderMixin", "PowerLoaderRegistryMixin" -> "create_power_loader";
            case "FtbInventoryMixin", "FtbInventoryScheduleMixin", "QuestPlayerContextMixin" -> "ftbquests";
            case "UltimineCaptureMixin", "UltimineLogMixin", "UltimineCooldownMixin" -> "ftbultimine";
            case "SimpleTombGravesMixin" -> "simpletomb";
            case "LeafDecayQueueMixin" -> "fastleafdecay";
            case "FrameworkEntityQueueMixin" -> "framework";
            case "ApothicDodgeMixin" -> "apothic_attributes";
            default -> null;
        };
        if (optional != null) {
            var file = LoadingModList.get().getModFileById(optional);
            if (file == null) {
                return false;
            }
            if (optional.equals("carpet")) {
                return file.getMods().stream().anyMatch(mod -> mod.getModId().equals("carpet")
                    && Set.of("1.4.147+v1.0.8-261202", "1.4.147+v1.0.8-260922").contains(mod.getVersion().toString()));
            }
            // Never redirect just the producer or just the consumer on an untested layout.
            if (optional.equals("l2tabs")) {
                return file.getMods().stream().anyMatch(mod -> mod.getModId().equals("l2tabs")
                    && Set.of("3.0.5+7", "3.0.6+7").contains(mod.getVersion().toString()));
            }
            if (optional.equals("create_central_kitchen") && LoadingModList.get().getModFileById("extradelight") == null) {
                return false;
            }
            if ((optional.equals("c6c") || optional.equals("sablecleanup")) && LoadingModList.get().getModFileById("sable") == null) {
                return false;
            }
            String layout = switch (optional) {
                case "c6c" -> "1.0.0.0";
                case "bakeries" -> "1.21.1-NeoForge-1.0.1";
                case "createfurnitureseats" -> "5.0";
                case "immersive_furniture" -> "0.3.3+1.21.1";
                case "netmusic" -> "1.5.1-neoforge+mc1.21.1";
                case "modernfix" -> "5.27.14+mc1.21.1";
                case "railways" -> "0.2.1+neoforge-mc1.21.1";
                case "create_central_kitchen" -> "2.5.0";
                case "constructionstick" -> "1.3.0";
                case "create_connected" -> "1.3.3-mc1.21.1";
                case "ferritecore" -> "7.0.3";
                case "create_pattern_schematics" -> "2.0.10";
                case "hotbath" -> "1.21.1-3.0.0";
                case "serverwarashi" -> "2.1.1.2";
                case "sablecleanup" -> "0.3.0";
                case "sable" -> "2.0.6";
                case "synaxis" -> "1.5.0";
                case "create_aeronautics_automated_logistics" -> "0.4.5";
                case "create_aeronautics_toolgun" -> "0.3.6";
                case "placebo" -> "9.9.1";
                case "exposure" -> "1.9.18";
                case "kaleidoscope_doll" -> "1.4.1-neoforge+mc1.21.1";
                case "kaleidoscope_end" -> "1.0.14-neoforge+mc1.21.1";
                case "createlazytick" -> "2.7.29-hotspot.3-6.0.10";
                case "fabric_transfer_api_v1" -> "5.4.3+a25cb45619";
                case "create" -> "6.0.10";
                case "createpropulsion" -> "1.1.4";
                case "offroad", "simulated", "aeronautics" -> "1.3.2";
                case "tracks" -> "1.0.5";
                case "ftbquests" -> "2101.1.26";
                case "ftbultimine" -> "2101.1.15";
                case "simpletomb" -> "1.21.1-1.4.4";
                case "fastleafdecay" -> "35";
                case "framework" -> "0.13.11";
                case "create_power_loader" -> "2.0.5-mc1.21.1";
                case "curios" -> "9.5.1+1.21.1";
                default -> null;
            };
            return layout == null || file.getMods().stream().anyMatch(mod ->
                optional.equals(mod.getModId()) && layout.equals(mod.getVersion().toString()));
        }
        if (mixinClassName.endsWith(".CreateWorldAttachedMixin")) {
            return LoadingModList.get().getModFileById("create") != null;
        }
        if (mixinClassName.startsWith("cn.disy920.dimparallel_factory.mixin.Propulsion")) {
            return LoadingModList.get().getModFileById("createpropulsion") != null;
        }
        if (mixinClassName.endsWith(".SableBeltCollisionMixin") || mixinClassName.endsWith(".SableKineticMoveMixin")) {
            return LoadingModList.get().getModFileById("sable") != null && LoadingModList.get().getModFileById("create") != null;
        }
        if (mixinClassName.endsWith(".FactoryControllerTickMixin") || mixinClassName.endsWith(".FactoryControllerGaugeMixin")
                || mixinClassName.endsWith(".FactoryControllerDemandMixin")) {
            return LoadingModList.get().getModFileById("createfactorycontroller") != null;
        }
		if (mixinClassName.equals("cn.disy920.dimparallel_factory.mixin.SableAnimationRandomMixin")
			|| mixinClassName.endsWith(".SableCollisionCallbackMixin")) {
			return LoadingModList.get().getModFileById("sable") != null;
		}
        if (mixinClassName.endsWith(".CreateTunnelFilterMixin") || mixinClassName.endsWith(".CreateTunnelDistributionMixin")
                || mixinClassName.endsWith(".CreateGaugeOrdersMixin") || mixinClassName.endsWith(".CreateRedstoneOrderMixin") || mixinClassName.endsWith(".CreateOrderPacketMixin") || mixinClassName.endsWith(".CreateTickerOrdersMixin")
                || mixinClassName.endsWith(".CreateTickerAddressAccessor") || mixinClassName.endsWith(".CreateInventoryIdentityMixin")
                || mixinClassName.endsWith(".CreatePackagerInventoryMixin")) {
            return LoadingModList.get().getModFileById("create") != null;
        }
		return true;
	}

    private static boolean addonCollision(String target, String mixin) {
        return mixin.endsWith(".SableShellCollisionMixin") || (mixin.endsWith(".SableBeltCollisionMixin")
            && target.equals("rbasamoyai.escalated.compat.sable.WalkwayBlockCallback"));
    }

    private static boolean matchesVersion(String id, Set<String> versions) {
        var file = LoadingModList.get().getModFileById(id);
        return file != null && file.getMods().stream().anyMatch(mod ->
            id.equals(mod.getModId()) && versions.contains(mod.getVersion().toString()));
    }

    private static void publishSableField(org.objectweb.asm.tree.ClassNode target, String name, String descriptor) {
        var field = target.fields.stream().filter(f -> f.name.equals(name) && f.desc.equals(descriptor)
            && (f.access & (Opcodes.ACC_STATIC | Opcodes.ACC_FINAL)) == Opcodes.ACC_STATIC)
            .findFirst().orElseThrow(() -> new IllegalStateException("Unexpected Sable field " + target.name + "." + name));
        field.access |= Opcodes.ACC_VOLATILE;
    }

	@Override
	public void acceptTargets(final Set<String> myTargets, final Set<String> otherTargets) {
	}

	@Override
	public @Nullable List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(
		final String targetClassName,
		final org.objectweb.asm.tree.ClassNode targetClass,
		final String mixinClassName,
		final IMixinInfo mixinInfo
	) {
	}

	@Override
	public void postApply(
		final String targetClassName,
		final org.objectweb.asm.tree.ClassNode targetClass,
		final String mixinClassName,
		final IMixinInfo mixinInfo
	) {
        if (mixinClassName.endsWith(".BoundTickerPositionMixin")) {
            cn.disy920.dimparallel_factory.core.TickerRemovalPatch.expose(targetClass);
            return;
        }
        if (addonCollision(targetClassName, mixinClassName)) {
            cn.disy920.dimparallel_factory.core.SableCollisionPatches.apply(targetClass, mixinClassName.endsWith(".SableShellCollisionMixin"));
            return;
        }
        if (mixinClassName.endsWith(".OffroadCursorMixin") || mixinClassName.endsWith(".SimulatedAssemblyScratchMixin")
                || mixinClassName.endsWith(".SimulatedMagnetScratchMixin")
                || mixinClassName.endsWith(".AeronauticsScratchMixin")) {
            cn.disy920.dimparallel_factory.core.SableMachinePatches.apply(targetClass);
            return;
        }
        if (mixinClassName.endsWith(".SableMaterialTableMixin")) {
            publishSableField(targetClass, "allMaterials", "Ljava/util/HashMap;");
            return;
        }
        if (mixinClassName.endsWith(".SableStepScopeMixin")) {
            // JNI helpers enter Sable's public collision callbacks without taking the tick lock.
            publishSableField(targetClass, "currentlySteppingSystem", "L" + targetClass.name + ";");
            publishSableField(targetClass, "IN_PHYSICS_STEP", "Z");
            return;
        }
        if (mixinClassName.endsWith(".CarpetSpawnReporterMixin") || mixinClassName.endsWith(".CarpetSpawnHooksMixin")) {
            int changed = cn.disy920.dimparallel_factory.core.CarpetSpawnPatches.apply(targetClass);
            if (changed == 0) {
                throw new IllegalStateException("Carpet spawn hooks missing on " + targetClassName);
            }
            return;
        }
        if (mixinClassName.endsWith(".LazyClockQueueMixin")) {
            // Protect both LinkedHashMaps, expiry and the shared count together.
            // The two methods do no world access. Client callbacks run after take returns.
            int changed = 0;
            for (var method : targetClass.methods) {
                if ((method.access & Opcodes.ACC_STATIC) != 0
                        && ((method.name.equals("enqueuePendingRequest")
                            && method.desc.equals("(Lnet/pinkcats/createlazytick/Channel/ClientData;)V"))
                        || (method.name.equals("takePendingRequest")
                            && method.desc.equals("(Ljava/lang/String;Lnet/minecraft/core/BlockPos;)Lnet/pinkcats/createlazytick/Channel/ClientData;")))) {
                    method.access |= Opcodes.ACC_SYNCHRONIZED;
                    changed++;
                }
            }
            if (changed != 2) {
                throw new IllegalStateException("Unexpected Create Lazy Tick packet queue");
            }
            return;
        }
        if (mixinClassName.endsWith(".LazyCrafterLookupMixin")) {
            cn.disy920.dimparallel_factory.core.CrafterLookupPatch.apply(targetClass);
            return;
        }
        if (mixinClassName.endsWith(".RailwayFlagsMixin")) {
            cn.disy920.dimparallel_factory.core.CallStatePatches.railways(targetClass);
            return;
        }
        switch (mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1)) {
            case "UltimineCaptureMixin" -> cn.disy920.dimparallel_factory.core.MiningPatch.apply(targetClass);
            case "UltimineLogMixin" -> cn.disy920.dimparallel_factory.core.SingletonQueues.guard(targetClass, "lastLogBroken", "Object2LongMap");
            case "UltimineCooldownMixin" -> cn.disy920.dimparallel_factory.core.SingletonQueues.guard(targetClass, "lastUltimineTime", "Map");
            case "LeafDecayQueueMixin" -> cn.disy920.dimparallel_factory.core.SingletonQueues.guard(targetClass, "plannedUpdates", "List");
            case "SimpleTombGravesMixin" -> cn.disy920.dimparallel_factory.core.SingletonQueues.guard(targetClass, "lastGraveList", "Map");
            case "FrameworkEntityQueueMixin" -> cn.disy920.dimparallel_factory.core.SingletonQueues.guard(targetClass, "pendingEntitiesForSync", "Set");
        }
        if (mixinClassName.endsWith(".ModernFixBatDateMixin")) {
            // May be absent when the ModernFix option is off. No world access inside the redirect.
            for (var method : targetClass.methods) {
                if ((method.access & Opcodes.ACC_STATIC) != 0
                        && method.name.endsWith("$modernfix$useCachedLocalDate")
                        && method.desc.equals("()Ljava/time/LocalDate;")) {
                    method.access |= Opcodes.ACC_SYNCHRONIZED;
                }
            }
            return;
        }
        if (mixinClassName.endsWith(".NetMusicSongsMixin")) {
            for (var field : targetClass.fields) {
                if (field.name.equals("SONGS") && field.desc.equals("Ljava/util/List;")) {
                    field.access |= Opcodes.ACC_VOLATILE;
                }
            }
            return;
        }
        if (mixinClassName.endsWith(".PatternSchematicPrinterMixin") || mixinClassName.endsWith(".PatternSchematicInstancesMixin")) {
            cn.disy920.dimparallel_factory.core.CallStatePatches.patterns(targetClass);
            return;
        }
        if (mixinClassName.endsWith(".KitchenRecipesMixin")
                || (mixinClassName.contains(".Shared") && mixinClassName.endsWith("TableMixin"))) {
            cn.disy920.dimparallel_factory.core.SharedTablePatches.apply(targetClass);
            return;
        }
		if (!mixinClassName.equals("cn.disy920.dimparallel_factory.mixin.SableRapierStepMixin")
			|| !targetClassName.equals("dev.ryanhcode.sable.physics.impl.rapier.Rapier3D")) {
			return;
		}
		// All scenes use this JNI bridge, including scene-less collider registry calls.
		// JVM method monitors are released on both normal and exceptional native returns.
		int required = Opcodes.ACC_STATIC | Opcodes.ACC_NATIVE;
		for (var method : targetClass.methods) {
			if ((method.access & required) == required) {
				method.access |= Opcodes.ACC_SYNCHRONIZED;
			}
		}
	}
}
