package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.rew1nd.sableschematicapi.survival.projector.ProjectorTerrainScanScheduler", remap = false)
abstract class SharedProjectorScanTableMixin {
    // ArrayList copies the synchronized set via toArray. Only filter that private work list.
    // Returning zero from scan would cancel an unfinished admission in the original scheduler.
    @ModifyExpressionValue(method = "tick", require = 1, at = @At(value = "NEW", target = "java/util/ArrayList"))
    private static ArrayList<?> dimparallel_factory$readyProjectors(ArrayList<?> snapshot) {
        if (IndependentFactories.enabled()) {
            snapshot.removeIf(entry -> entry instanceof BlockEntity projector
                && projector.getLevel() instanceof ServerLevel level && IndependentFactories.deferWhileBusy(level));
        }
        return snapshot;
    }
}

@Pseudo
@Mixin(targets = "dev.rew1nd.sableschematicapi.survival.projector.ProjectorRevealGroups", remap = false)
abstract class SharedProjectorRevealTableMixin {
    // Login and dimension changes can overlap a worker finishing a reveal. Don't hold the table
    // monitor during packet sends. The handle map keeps its original identity semantics.
    @WrapOperation(method = "sync", require = 1, at = @At(value = "INVOKE",
        target = "Ljava/util/Map;values()Ljava/util/Collection;"))
    private static Collection<?> dimparallel_factory$revealSnapshot(Map<?, ?> active, Operation<Collection<?>> values) {
        synchronized (active) {
            return List.copyOf(values.call(active));
        }
    }
}

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.entities.diagram.DiagramEntity", remap = false)
abstract class SharedSimulatedDiagramTableMixin {
    // postPhysicsTick consumes each world's recording tickets and the ship's force history.
    @Inject(method = "queueDiagramDataFor", require = 1, at = @At("HEAD"))
    private static void dimparallel_factory$recordOnOwner(SubLevel ship, ServerPlayer player, CallbackInfo ci) {
        if (ship != null && ship.getLevel() instanceof ServerLevel level) {
            IndependentFactories.acquire(level);
        }
    }
}

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.blocks.handle.ServerHandleHoldingHandler", remap = false)
abstract class SimulatedHandlePacketMixin {
    // Netty can encode the packet after another player has released a handle.
    @ModifyArg(method = "sync", index = 0, require = 1, at = @At(value = "INVOKE",
        target = "Ldev/simulated_team/simulated/network/packets/handle/ClientboundPlayersHoldingHandlePacket;<init>(Ljava/util/Collection;)V"))
    private static Collection<UUID> dimparallel_factory$heldPlayers(Collection<UUID> players) {
        return List.copyOf(players);
    }
}
