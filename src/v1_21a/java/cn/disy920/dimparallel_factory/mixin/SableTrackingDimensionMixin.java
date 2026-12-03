package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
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
        ServerPlayer player = original.call(list, id);
        if (!cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()) {
            return player;
        }
        return player != null && player.serverLevel() == level ? player : null;
    }
}
