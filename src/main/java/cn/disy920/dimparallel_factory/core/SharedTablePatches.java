package cn.disy920.dimparallel_factory.core;

import java.util.Set;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/** Post-apply hook. Only wrap the selected tables at initialization, keeping the field final. */
public final class SharedTablePatches {
    private static final String MIMIC_DEATH = "com/nobodiiiii/createbiotech/content/slimemimic/SlimeMimicDeathHandler";
    private static final String SURGICAL_TABLE = "com/nobodiiiii/createbiotech/content/surgery/SurgicalTableSupportManager";

    private SharedTablePatches() {}

    public static int apply(ClassNode target) {
        Set<String> fields = switch (target.name) {
            case MIMIC_DEATH,
                 "com/nobodiiiii/createbiotech/content/slimemimic/SlimeMimicCarriedDrops" ->
                Set.of("PENDING");
            case SURGICAL_TABLE ->
                Set.of("REMOVALS", "SUBJECT_HOLDERS", "PENDING_RELEASES", "SPAWN_QUEUES");
            case "dev/ryanhcode/sable/physics/config/dimension_physics/DimensionPhysicsData" ->
                Set.of("DIMENSION_PHYSICS_DATA", "DEFAULT_DIMENSION_PHYSICS_DATA");
            case "com/simibubi/create/foundation/recipe/RecipeFinder" ->
                Set.of("create_central_kitchen$CACHED_MIXING_RECIPE", "create_central_kitchen$CACHED_COMPACTING_RECIPE");
            case "com/hlysine/create_connected/content/redstonelinkwildcard/LinkWildcardNetworkHandler" ->
                Set.of("transmitter_connections", "receiver_connections");
            case "dev/xkmc/l2tabs/compat/common/CuriosEventHandler" ->
                Set.of("MAP");
            case "malte0811/ferritecore/impl/BlockStateCacheImpl" ->
                Set.of("CACHE_COLLIDE", "CACHE_PROJECT", "CACHE_FACE_STURDY");
            case "com/verr1/synaxis/foundation/input/tweak/TweakControllerServerRecorder" ->
                Set.of("RECORDED_INPUTS");
            case "net/sprocketgames/create_aeronautics_automated_logistics/cargo/CargoStorageRootResolver" ->
                Set.of("METHOD_CACHE");
            case "net/sprocketgames/create_aeronautics_automated_logistics/cargo/CustomCargoEndpointSupport" ->
                Set.of("CLASS_CACHE", "CTOR_CACHE", "METHOD_CACHE");
            case "net/sprocketgames/create_aeronautics_automated_logistics/service/ShipRecoveryService$StoredShipScanCacheHolder" ->
                Set.of("CACHE_BY_SERVER");
            case "com/enxv/aeronauticsstructuretool/toolgun/constraint/ConstraintRuntimeRepository" ->
                Set.of("CONSTRAINTS");
            case "com/enxv/aeronauticsstructuretool/toolgun/constraint/lifecycle/ConstraintLifecycleManager" ->
                Set.of("restoreStates", "observedContainers");
            case "com/enxv/aeronauticsstructuretool/toolgun/constraint/lifecycle/ConstraintChunkLifecycleMonitor" ->
                Set.of("statesByLevel");
            case "dev/simulated_team/simulated/content/blocks/redstone_magnet/MagnetMap" ->
                Set.of("magnetMap", "pairMap");
            case "com/enxv/aeronauticsstructuretool/toolgun/weld/PendingWeldMoveTracker" ->
                Set.of("ORIGINAL_POSITIONS");
            case "com/enxv/aeronauticsstructuretool/printer/PortableStructurePrinterPlacementGate" ->
                Set.of("PENDING");
            case "com/enxv/aeronauticsstructuretool/vehicle/storage/StoredVehicleIndex" ->
                Set.of("CACHE");
            case "io/github/mortuusars/exposure/server/CameraInstances" ->
                Set.of("INSTANCES");
            case "dev/shadowsoffire/placebo/util/PlaceboTaskQueue$Impl" ->
                Set.of("TASKS");
            case "org/sinytra/fabric/transfer_api/TransferApiNeoCompat" -> Set.of("CAPS");
            case "net/pinkcats/createlazytick/helper/RecipeCacheTool" -> Set.of("CrafterRecipeCache");
            case "com/mred231/aeroworks/content/gyroscope/GyroscopeController" ->
                Set.of("INSTANCES");
            case "dev/khloeleclair/create/additionallogistics/common/content/kinetics/lazy/base/AbstractLowEntityKineticBlockEntity" ->
                Set.of("dirtyPositions");
            case "net/liukrast/deployer/lib/logistics/packagerLink/LogisticsGenericManager" ->
                Set.of("ACCURATE_SUMMARIES", "SUMMARIES");
            case "net/fxnt/fxntstorage/backpack/upgrade/jetpack/JetpackManager" ->
                Set.of("SERVER");
            case "net/fxnt/fxntstorage/util/EventHandler" ->
                Set.of("playersUsingBackpackArrows");
            case "dev/rew1nd/sableschematicapi/survival/BlueprintBlockCostRules" ->
                Set.of("BLOCK_CACHE", "STATE_CACHE");
            case "dev/rew1nd/sableschematicapi/sublevel/RuntimeSubLevelStaticService" ->
                Set.of("LOCKS", "PENDING_STATES");
            case "dev/rew1nd/sableschematicapi/survival/projector/ProjectorTerrainScanScheduler" ->
                Set.of("ACTIVE");
            case "dev/rew1nd/sableschematicapi/survival/projector/ProjectorRevealGroups" ->
                Set.of("BY_HANDLE", "ACTIVE");
            case "dev/simulated_team/simulated/content/entities/diagram/DiagramEntity" ->
                Set.of("queuedDiagramRecordings");
            case "top/theillusivec4/curios/common/event/CuriosEventHandler" ->
                Set.of("enderManMaskCache");
            case "dev/eriksonn/aeronautics/api/levitite_blend_crystallization/LevititeCrystallizerManager" ->
                Set.of("tickers");
            case "squeek/appleskin/network/SyncHandler" ->
                Set.of("lastSaturationLevels", "lastExhaustionLevels");
            case "plus/dragons/createdragonsplus/integration/simulated/common/fluids/tank/FragileFluidTankImpactDispatcher" ->
                Set.of("PENDING");
            case "com/hlysine/create_power_loader/content/ChunkLoadManager" ->
                Set.of("savedForcedChunks", "allLoaders", "unforceQueue");
            case "com/jesz/createdieselgenerators/events/GameEvents" ->
                Set.of("toExplode");
            case "com/yision/fluidlogistics/content/fluids/fluidPump/FluidPumpNetworkUpdater" ->
                Set.of("LOADED_FLUID_PUMPS");
            case "com/bmt/kaleidoscope_chinesefood/event/FoodEventHandler" ->
                Set.of("preEatFoodLevels", "preDamageAbsorption", "pendingTasks");
            case "com/bmt/kaleidoscope_compat/event/PhantomScarecrowHandler" ->
                Set.of("phantomStates");
            case "com/bmt/kaleidoscope_world_liquor/event/DollInteractionEvents" ->
                Set.of("DOLL_FEED_COOLDOWNS");
            case "com/bmt/kaleidoscope_world_liquor/event/SoundEvents" ->
                Set.of("drinkingTicksMap");
            case "com/lothrazar/simpletomb/event/PlayerTombEvents" ->
                Set.of("keepingMap");
            case "net/levelsfr/createadvancedoptimization/optimization/processing/ProcessingMemoizationService" ->
                Set.of("BASIN_CACHE", "CRAFTER_CACHE");
            case "dan200/computercraft/shared/util/TickScheduler" ->
                Set.of("delayed");
            case "dev/ftb/mods/ftbchunks/PlayerNotifier" ->
                Set.of("lastNotified");
            case "noobanidus/mods/lootr/common/api/data/NewTickingData" ->
                Set.of("CACHED_NAMES", "CACHED_FILE_NAMES");
            case "com/kreidev/cmpackagecouriers/CourierTarget" ->
                Set.of("activeTargets");
            case "dan200/computercraft/shared/peripheral/monitor/MonitorWatcher" ->
                Set.of("watching");
            case "com/mastermarisa/maid_restaurant/event/MaidTracker" ->
                Set.of("maids");
            default -> Set.of();
        };
        int patched = 0;
        for (var method : target.methods) {
            // The magnet and constraint managers are shared instances. Wrap only their outer
            // weak-key index, leaving the objects under each world key on their owning thread.
            boolean constructor = method.name.equals("<init>");
            if (!method.name.equals("<clinit>")) {
                patched += guardCalls(target.name, method);
                if (!constructor || fields.isEmpty()) {
                    continue;
                }
            }
            int write = constructor ? Opcodes.PUTFIELD : Opcodes.PUTSTATIC;
            for (var insn : method.instructions.toArray()) {
                if (!(insn instanceof FieldInsnNode field) || insn.getOpcode() != write
                    || !field.owner.equals(target.name) || !fields.contains(field.name)) {
                    continue;
                }
                String owner = "java/util/Collections";
                String wrap;
                switch (field.desc) {
                    case "Ljava/util/Collection;" -> {
                        owner = "cn/disy920/dimparallel_factory/core/ConcurrentTables";
                        wrap = "recipes";
                    }
                    case "Ljava/util/Set;" -> wrap = "synchronizedSet";
                    case "Ljava/util/Map;" -> {
                        // Level callbacks iterate live values/entries while other worlds add or
                        // remove pending work. Do not hold a global monitor while spawning entities.
                        boolean liveBioTechView = (target.name.equals(MIMIC_DEATH) && field.name.equals("PENDING"))
                            || (target.name.equals(SURGICAL_TABLE) && field.name.equals("PENDING_RELEASES"));
                        if (liveBioTechView || field.name.equals("activeTargets") || field.name.endsWith("DIMENSION_PHYSICS_DATA")) {
                            owner = "cn/disy920/dimparallel_factory/core/ConcurrentTables";
                            wrap = "concurrentMap";
                        } else {
                            // Preserve LRU eviction, identity and weak key semantics of the original map.
                            wrap = "synchronizedMap";
                        }
                    }
                    case "Ljava/util/Queue;" -> {
                        owner = "cn/disy920/dimparallel_factory/core/ConcurrentTables";
                        wrap = "monitors";
                    }
                    case "Ljava/util/List;" -> {
                        if (field.name.equals("maids")) {
                            owner = "cn/disy920/dimparallel_factory/core/ConcurrentTables";
                            wrap = "maids";
                        } else {
                            wrap = "synchronizedList";
                        }
                    }
                    case "Lit/unimi/dsi/fastutil/objects/Object2ObjectMap;",
                         "Lit/unimi/dsi/fastutil/objects/Object2LongMap;" -> {
                        owner = field.desc.substring(1, field.desc.length() - 1) + "s";
                        wrap = "synchronize";
                    }
                    default -> { continue; }
                }
                method.instructions.insertBefore(field, new MethodInsnNode(Opcodes.INVOKESTATIC,
                    owner, wrap, "(" + field.desc + ")" + field.desc, false));
                patched++;
            }
        }
        return patched;
    }

    private static int guardCalls(String name, MethodNode method) {
        // The read, change of epoch and write belong to one operation. No server/level tick is locked.
        boolean compound = switch (name) {
            case "dev/example/createfurnitureseats/SableSeatBridge" ->
                Set.of("initReflection", "getNativeRefurbishedSeatClass", "getNativeAdditionalLogisticsSeatClass",
                    "initNativeUnusualSeatClasses").contains(method.name);
            case "mrbysco/constructionstick/basics/StickUtil" -> method.name.equals("getAllUpgrades");
            case "com/bmt/kaleidoscope_end/event/EventHandler" ->
                Set.of("isEndMob", "clearEndMobsCache", "loadEndMobsFromConfig").contains(method.name);
            case "com/github/ysbbbbbb/kaleidoscopedoll/event/PhantomSpawnEvent" ->
                method.name.equals("getRandomDollBlock");
            case "io/github/nbcss/createfactorycontroller/content/promise/PromiseCounts" ->
                Set.of("owned", "address", "onAdded").contains(method.name);
            case "com/whisent/powerful_dummy/dps/DpsTracker" ->
                Set.of("onEntityDamage", "checkAndResetDps", "getDps", "getDpsData").contains(method.name);
            case "io/redspace/ironsjewelry/utils/DamageHelper" ->
                method.name.equals("ignoreNextKnockback") || method.name.equals("cancelKnockback");
            case "rbasamoyai/escalated/advancements/WalkwayTravelTracker" ->
                method.name.equals("trackPlayerOnWalkway") || method.name.equals("stopTrackingPlayerOnWalkway");
            default -> false;
        };
        if (compound && (method.access & Opcodes.ACC_STATIC) != 0) {
            method.access |= Opcodes.ACC_SYNCHRONIZED;
            return 1;
        }
        if (name.equals("com/enxv/aeronauticsstructuretool/toolgun/constraint/ConstraintRuntimeRepository")) {
            int snapshots = 0;
            for (var op : method.instructions.toArray()) {
                if (op instanceof MethodInsnNode call && call.owner.equals("java/util/Map")
                        && call.name.equals("values") && call.desc.equals("()Ljava/util/Collection;")) {
                    method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC,
                        "cn/disy920/dimparallel_factory/core/ConcurrentTables", "orderedValues",
                        "(Ljava/util/Map;)Ljava/util/Collection;", false));
                    snapshots++;
                }
            }
            return snapshots;
        }

        // These mods declare concrete maps. Leave the field type and the original collection intact.
        String field = switch (name) {
            case "com/github/tartaricacid/touhoulittlemaid/compat/extracontainer/MaidContainerCache" -> "CACHE";
            case "com/pedrorok/hypertube/core/travel/TravelManager" -> "travelDataMap";
            case "alabaster/hearthandharvest/common/event/CleaverEvents" -> "CLEAVER_KILL";
            case "dev/xkmc/l2damagetracker/contents/attack/AttackEventHandler" -> "PLAYER";
            case "einstein/usefulslime/UsefulSlime", "einstein/usefulslime/util/BounceHandler" -> "BOUNCING_ENTITIES";
            default -> null;
        };
        if (field == null) {
            return 0;
        }
        int changes = 0;
        String owner = null;
        for (var insn : method.instructions.toArray()) {
            if (insn instanceof FieldInsnNode f && insn.getOpcode() == Opcodes.GETSTATIC && f.name.equals(field)
                    && (f.owner.equals(name) || f.owner.equals("einstein/usefulslime/util/BounceHandler"))) {
                owner = f.desc.substring(1, f.desc.length() - 1);
            }
            if (!(insn instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKEVIRTUAL
                    || !call.owner.equals(owner)) {
                continue;
            }
            owner = null;
            switch (call.name + call.desc) {
                case "put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", "get(Ljava/lang/Object;)Ljava/lang/Object;",
                     "remove(Ljava/lang/Object;)Ljava/lang/Object;", "containsKey(Ljava/lang/Object;)Z", "clear()V", "size()I" -> {
                    method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC,
                        "cn/disy920/dimparallel_factory/core/ConcurrentTables", call.name,
                        "(Ljava/util/Map;" + call.desc.substring(1), false));
                    changes++;
                }
                default -> { }
            }
        }
        return changes;
    }
}
