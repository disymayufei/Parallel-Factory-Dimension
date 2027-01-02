package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.jetbrains.annotations.Nullable;

/** Sable 的移除数据包只包含地块坐标，没有维度标识。 */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.sublevel.system.SubLevelTrackingSystem", remap = false)
public abstract class SableTrackingDimensionMixin {
    @Shadow @Final private ServerLevel level;

    @WrapOperation(method = {"tick", "lambda$serverWidePlayerSink$0"}, remap = false,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/players/PlayerList;getPlayer(Ljava/util/UUID;)Lnet/minecraft/server/level/ServerPlayer;", remap = true))
    private @Nullable ServerPlayer dimparallel_factory$onlyPlayersInSourceLevel(PlayerList list, UUID id, Operation<ServerPlayer> original) {
        if (!DimensionTickCoordinator.serverFeaturesEnabled()) {
            return original.call(list, id);
        }
        if (DimensionTickCoordinator.isParallelThread()) {
            return DimensionTickCoordinator.trackedPlayerOnWorker(level, id);
        }
        ServerPlayer player = original.call(list, id);
        return player != null && player.serverLevel() == level ? player : null;
    }
}

// ChunkMap and ServerLevelPlot also resolve recipients without going through the tracking system.
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.sublevel.SubLevelContainer", remap = false)
abstract class SablePlotTrackingMixin {
    @Shadow @Final private Level level;

    @WrapOperation(method = "getPlayersTracking", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/players/PlayerList;getPlayer(Ljava/util/UUID;)Lnet/minecraft/server/level/ServerPlayer;", remap = true))
    private @Nullable ServerPlayer dimparallel_factory$plotRecipient(PlayerList list, UUID id, Operation<ServerPlayer> original) {
        if (DimensionTickCoordinator.isParallelThread()) {
            return level instanceof ServerLevel source ? DimensionTickCoordinator.trackedPlayerOnWorker(source, id) : null;
        }
        var player = original.call(list, id);
        return player != null && DimensionTickCoordinator.serverFeaturesEnabled() && player.serverLevel() != level
            ? null : player;
    }
}

// BetterTPS replaces Sable's tick and performs the fallback lookup in its own engine.
@Pseudo
@Mixin(targets = "com.moepus.sablebettertps.tracking.SubLevelTrackingEngine", remap = false)
abstract class SableBetterTpsTrackingMixin {
    @WrapOperation(method = "beginTick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/players/PlayerList;getPlayer(Ljava/util/UUID;)Lnet/minecraft/server/level/ServerPlayer;", remap = true))
    private @Nullable ServerPlayer dimparallel_factory$localTracker(PlayerList list, UUID id,
            Operation<ServerPlayer> original, @Local ServerLevel level) {
        return DimensionTickCoordinator.isParallelThread()
            ? DimensionTickCoordinator.trackedPlayerOnWorker(level, id) : original.call(list, id);
    }
}

// Logout and respawn also purge trackers in unrelated dimensions. Leave an active world's
// player map, ship lists and pending additions to its owner until a safe handoff.
@Pseudo
@Mixin(targets = "com.moepus.sablebettertps.tracking.PlayerTrackingPurger", remap = false)
abstract class SableBetterTpsPurgeMixin {
    @WrapMethod(method = "purgeInLevel")
    private static void dimparallel_factory$purge(ServerLevel level, UUID id, Operation<Void> original) {
        if (DimensionTickCoordinator.isEnabled() && IndependentFactories.needsWorldHandoff(level)) {
            DimensionTickCoordinator.deferTo(level, () -> original.call(level, id));
        } else {
            original.call(level, id);
        }
    }
}
