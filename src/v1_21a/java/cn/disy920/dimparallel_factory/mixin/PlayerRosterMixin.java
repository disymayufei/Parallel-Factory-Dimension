package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.PlayerRoster;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Only the server edits the roster. Dimension ticks can overlap admission, respawn and logout. */
// Sable overwrites broadcast at priority 1000 to measure distances across plots.
// Keep its method and change only the roster it iterates.
@Mixin(value = PlayerList.class, priority = 1100)
abstract class PlayerRosterMixin {
    @Shadow @Final private List<ServerPlayer> players;
    @Unique private volatile PlayerRoster dimparallel_factory$roster = PlayerRoster.copyOf(List.of());

    @WrapOperation(method = {"placeNewPlayer", "remove", "respawn"}, require = 4, at = {
        @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"),
        @At(value = "INVOKE", target = "Ljava/util/List;remove(Ljava/lang/Object;)Z")
    })
    private boolean dimparallel_factory$publishRoster(List<?> list, Object player, Operation<Boolean> original) {
        boolean changed = original.call(list, player);
        if (changed && list == players && DimensionTickCoordinator.serverFeaturesEnabled()) {
            dimparallel_factory$roster = PlayerRoster.copyOf(players);
        }
        return changed;
    }

    @ModifyReturnValue(method = "getPlayers", at = @At("RETURN"))
    private List<ServerPlayer> dimparallel_factory$online(List<ServerPlayer> original) {
        return DimensionTickCoordinator.isParallelThread() ? dimparallel_factory$roster.players() : original;
    }

    @ModifyExpressionValue(method = "getPlayer", at = @At(value = "FIELD",
        target = "Lnet/minecraft/server/players/PlayerList;playersByUUID:Ljava/util/Map;"))
    private Map<UUID, ServerPlayer> dimparallel_factory$byId(Map<UUID, ServerPlayer> original) {
        return DimensionTickCoordinator.isParallelThread() ? dimparallel_factory$roster.byId() : original;
    }

    @ModifyExpressionValue(method = {
        "broadcastAll(Lnet/minecraft/network/protocol/Packet;)V",
        "broadcastAll(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/resources/ResourceKey;)V",
        "broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Ljava/util/function/Function;Z)V",
        "broadcastChatMessage(Lnet/minecraft/network/chat/PlayerChatMessage;Ljava/util/function/Predicate;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/network/chat/ChatType$Bound;)V",
        "getPlayerCount", "getPlayersWithAddress"
    }, at = @At(value = "FIELD", target = "Lnet/minecraft/server/players/PlayerList;players:Ljava/util/List;"))
    private List<ServerPlayer> dimparallel_factory$iteration(List<ServerPlayer> original) {
        return DimensionTickCoordinator.isParallelThread() ? dimparallel_factory$roster.players() : original;
    }

    // Vanilla broadcast and name lookups read the field again for each size() and get().
    // Keep one snapshot per invocation, including across nested sends and concurrent logouts.
    @ModifyExpressionValue(method = {"broadcast", "broadcastSystemToAllExceptTeam", "getPlayerNamesArray", "getPlayerByName"},
        at = @At(value = "FIELD", target = "Lnet/minecraft/server/players/PlayerList;players:Ljava/util/List;"))
    private List<ServerPlayer> dimparallel_factory$recipients(List<ServerPlayer> original,
            @Share("roster") LocalRef<List<ServerPlayer>> captured) {
        if (captured.get() == null) {
            captured.set(DimensionTickCoordinator.isParallelThread() ? dimparallel_factory$roster.players() : original);
        }
        return captured.get();
    }
}
