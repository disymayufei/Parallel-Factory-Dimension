package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactorySablePacketGuard;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 权限变化后仍允许结束拖拽，锁定操作则需要检查权限。 */
@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.network.packets.physics_staff.PhysicsStaffActionPacket", remap = false)
public abstract class SimulatedStaffActionProtectionMixin {
    @Inject(method = "handle", at = @At(value = "INVOKE", target = "Ldev/simulated_team/simulated/content/physics_staff/PhysicsStaffServerHandler;toggleLock(Ljava/util/UUID;)V"), cancellable = true, remap = false)
    private void dimparallel_factory$protectLock(@Coerce Object context, CallbackInfo ci) {
        if (!FactorySablePacketGuard.mayUse(context, "sable_gizmo")) {
            ci.cancel();
        }
    }
}
