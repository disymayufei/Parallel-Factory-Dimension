package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.travel.FactoryPortals;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.permission.FactoryAdmission;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PortalProcessor;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PortalProcessor.class)
public abstract class FactoryPortalDestinationMixin {
    @Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$blockFactoryOrigin(ServerLevel origin, Entity entity, CallbackInfoReturnable<DimensionTransition> ci) {
        if (FactoryPortals.disabledIn(origin)) {
            ci.setReturnValue(null);
        }
    }

    @Inject(method = "getPortalDestination", at = @At("RETURN"), cancellable = true)
    private void dimparallel_factory$blockFactoryDestination(ServerLevel origin, Entity entity, CallbackInfoReturnable<DimensionTransition> ci) {
        var transition = ci.getReturnValue();
        if (transition != null && FactoryPortals.disabledIn(transition.newLevel())) {
            if (entity instanceof ServerPlayer player
                    && FactoryPortals.isEndExit(origin, (PortalProcessor)(Object)this)
                    && player.getRespawnPosition() != null && player.getRespawnDimension() == transition.newLevel().dimension()
                    && FactoryAdmission.mayStay(FactoryRuntime.require(origin.getServer()), player.getRespawnDimension().location().toString(),
                        player.getUUID(), player.hasPermissions(2))) {
                return;
            }
            ci.setReturnValue(null);
        }
    }
}
