package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.Collections;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.ModifyArg;

// These server-side requests run outside the level tick. Acquire before resolving the
// container, while no ship, holding chunk or physics lock has been borrowed from it.
@Pseudo
@Mixin(targets = {
    "dev.rew1nd.sableschematicapi.sublevel.SubLevelDirectoryService",
    "dev.rew1nd.sableschematicapi.sublevel.SubLevelGroupService",
    "dev.rew1nd.sableschematicapi.sublevel.SubLevelStorageFlushService",
    "dev.rew1nd.sableschematicapi.sublevel.PendingSubLevelLoadTeleportService"
}, remap = false)
abstract class SablePhotomancyAccessMixin {
    @ModifyArg(method = {"list", "addLoadedConnectionEdges", "flush", "requestTeleportSubLevelToPlayer",
            "requestTeleportPlayerToBody", "requestTeleportGroupToPlayerSnapshot", "tickRequest"},
        index = 0, require = 1, at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/api/sublevel/SubLevelContainer;getContainer(Lnet/minecraft/server/level/ServerLevel;)Ldev/ryanhcode/sable/api/sublevel/ServerSubLevelContainer;"))
    private static ServerLevel dimparallel_factory$subLevelAccess(ServerLevel level) {
        IndependentFactories.acquire(level);
        return level;
    }
}

// These operations also touch holding chunks and tickets before or without a container lookup.
@Pseudo
@Mixin(targets = {
    "dev.rew1nd.sableschematicapi.sublevel.LoadedSubLevelTeleportService",
    "dev.rew1nd.sableschematicapi.sublevel.PendingSubLevelDirectoryRemovalService",
    "dev.rew1nd.sableschematicapi.sublevel.RuntimeSubLevelStaticService",
    "dev.rew1nd.sableschematicapi.sublevel.SubLevelManagementService",
    "dev.rew1nd.sableschematicapi.network.BlueprintToolServerActions",
    "dev.rew1nd.sableschematicapi.compat.simulated.SimulatedPhysicsStaffLockCompat"
}, remap = false)
abstract class SablePhotomancyWorldMixin {
    @ModifyExpressionValue(method = {"teleportPlayerTo", "findLoaded", "tickJob", "startRecord",
            "releaseCurrentTickets", "setStatic", "rename", "handleToggleSubLevelStatic",
            "isStatic(Lnet/minecraft/server/MinecraftServer;Lnet/minecraft/resources/ResourceKey;Ljava/util/UUID;)Z"},
        require = 1, at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/server/MinecraftServer;getLevel(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/server/level/ServerLevel;"))
    private static ServerLevel dimparallel_factory$targetWorld(ServerLevel level) {
        if (level != null) {
            IndependentFactories.acquire(level);
        }
        return level;
    }
}

@Pseudo
@Mixin(targets = "dev.rew1nd.sableschematicapi.sublevel.RuntimeSubLevelStaticService", remap = false)
abstract class SharedPhotomancyTableMixin {
    // SharedTablePatches protects the two outer maps. isStatic can query the per-world
    // pending table before looking up the world, concurrently with a load observer.
    @ModifyArg(method = {"locks", "pendingStates"}, index = 1, require = 2, at = @At(value = "INVOKE",
        target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"))
    private static Function<Object, Map<?, ?>> dimparallel_factory$protectStates(Function<Object, Map<?, ?>> create) {
        return key -> Collections.synchronizedMap(create.apply(key));
    }
}

@Pseudo
@Mixin(targets = {
    "com.swigbox.sablecleanup.actions.SubLevelListBuilder",
    "com.swigbox.sablecleanup.actions.SubLevelActionExecutor",
    "com.swigbox.sablecleanup.diagram.DiagramExtractor"
}, remap = false)
abstract class SableCleanupAccessMixin {
    @ModifyArg(method = {"buildAndSend", "execute", "executeBulk", "executeRename", "handle"},
        index = 0, require = 1, at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/api/sublevel/SubLevelContainer;getContainer(Lnet/minecraft/server/level/ServerLevel;)Ldev/ryanhcode/sable/api/sublevel/ServerSubLevelContainer;"))
    private static ServerLevel dimparallel_factory$cleanupWorld(ServerLevel level) {
        IndependentFactories.acquire(level);
        return level;
    }
}

@Pseudo
@Mixin(targets = "com.swigbox.sablecleanup.unloaded.UnloadedSubLevelLoader", remap = false)
abstract class SableCleanupPendingMixin {
    @ModifyExpressionValue(method = "onServerTick", require = 4, at = @At(value = "FIELD",
        target = "Lcom/swigbox/sablecleanup/unloaded/UnloadedSubLevelLoader$Pending;level:Lnet/minecraft/server/level/ServerLevel;"))
    private ServerLevel dimparallel_factory$pendingWorld(ServerLevel level) {
        IndependentFactories.acquire(level);
        return level;
    }
}

@Pseudo
@Mixin(targets = "com.verr1.synaxis.foundation.physics.PhysicsTrackRedirectBus", remap = false)
abstract class SableSynaxisAccessMixin {
    @Shadow @Final private Map<ResourceKey<Level>, Object> dirtyDimensions;

    // flushDirtyDimensions has already copied and cleared this map and still holds the
    // redirect bus monitor. An assembly on a worker may need that very monitor to finish.
    @ModifyExpressionValue(method = "flushDirtyDimensions", require = 1, at = @At(value = "INVOKE", remap = true,
        target = "Lnet/minecraft/server/MinecraftServer;getLevel(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/server/level/ServerLevel;"))
    private ServerLevel dimparallel_factory$redirectWhenReady(ServerLevel level,
            @Local Map.Entry<ResourceKey<Level>, Object> entry) {
        if (level != null && IndependentFactories.deferWhileBusy(level)) {
            dirtyDimensions.putIfAbsent(entry.getKey(), entry.getValue());
            return null;
        }
        return level;
    }
}

@Pseudo
@Mixin(targets = "net.sprocketgames.create_aeronautics_automated_logistics.service.ShipRecoveryService", remap = false)
abstract class SableShipRecoveryMixin {
    @ModifyArg(method = {"scanStoredShips", "moveStoredShip"}, index = 0, require = 2,
        at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/api/sublevel/ServerSubLevelContainer;getContainer(Lnet/minecraft/server/level/ServerLevel;)Ldev/ryanhcode/sable/api/sublevel/ServerSubLevelContainer;"))
    private static ServerLevel dimparallel_factory$storedShips(ServerLevel level) {
        IndependentFactories.acquire(level);
        return level;
    }
}

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.physics_staff.PhysicsStaffServerHandler", remap = false)
abstract class SableStaffSyncMixin {
    @ModifyArg(method = "sendAllData", index = 0, require = 1,
        at = @At(value = "INVOKE", target = "Ldev/simulated_team/simulated/content/physics_staff/PhysicsStaffServerHandler;get(Lnet/minecraft/server/level/ServerLevel;)Ldev/simulated_team/simulated/content/physics_staff/PhysicsStaffServerHandler;"))
    private static ServerLevel dimparallel_factory$loginSync(ServerLevel level) {
        IndependentFactories.acquire(level);
        return level;
    }

    // A drag updates its anchor in place. A packet can still be queued for encoding at that time.
    @ModifyArg(method = "makeSessionsPacket", index = 1, require = 1,
        at = @At(value = "INVOKE", target = "Lnet/createmod/catnip/data/Pair;of(Ljava/lang/Object;Ljava/lang/Object;)Lnet/createmod/catnip/data/Pair;"))
    private static Object dimparallel_factory$snapshotAnchor(Object anchor) {
        return anchor instanceof Vector3d vector ? new Vector3d(vector) : anchor;
    }

    // Serialize the level's state on its owner. Only the server can iterate the global recipient list.
    @WrapOperation(method = {"sendDragSessionsToClients", "sendLocksToClients"}, require = 2,
        at = @At(value = "INVOKE", target = "Lfoundry/veil/api/network/VeilPacketManager$PacketSink;sendPacket([Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V"))
    private void dimparallel_factory$sendStaffUpdate(@Coerce Object sink, CustomPacketPayload[] payloads,
            Operation<Void> original) {
        if (DimensionTickCoordinator.isParallelThread()) {
            DimensionTickCoordinator.deferToServerThread(() -> original.call(sink, payloads));
        } else {
            original.call(sink, payloads);
        }
    }
}
