package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 权限变化或玩家离开后，在该维度下一刻结束现有拖拽。 */
@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.physics_staff.PhysicsStaffServerHandler", remap = false)
public abstract class SimulatedStaffSessionProtectionMixin {
    @Shadow @Final private Map<UUID, ?> draggingSessions;
    @Shadow private ServerLevel level;
    @Shadow
    public abstract void stopDragging(UUID player);

    @Inject(method = "tick", at = @At("HEAD"), remap = false)
    private void dimparallel_factory$revokeDrags(CallbackInfo ci) {
        if (!DimensionTickCoordinator.serverFeaturesEnabled() || !(level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)) {
            return;
        }
        for (UUID id : new ArrayList<>(draggingSessions.keySet())) {
            var player = DimensionTickCoordinator.isParallelThread()
                ? DimensionTickCoordinator.trackedPlayerOnWorker(level, id) : level.getServer().getPlayerList().getPlayer(id);
            if (player == null || player.serverLevel() != level || !FactoryProtection.canPlayerPerformAt(level, player, "sable_gizmo")) {
                stopDragging(id);
            }
        }
    }
}
