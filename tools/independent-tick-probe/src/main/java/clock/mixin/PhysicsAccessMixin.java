package clock.mixin;

import clock.PhysicsAccessProbe;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer", remap = false)
abstract class PhysicsAccessMixin {
    @Inject(method = {"getAllSubLevels", "getHoldingChunkMap"}, at = @At("HEAD"), require = 2)
    private void clock$observe(CallbackInfoReturnable<?> cir) {
        PhysicsAccessProbe.read(this);
    }
}

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.sublevel.SubLevelContainer", remap = false)
abstract class PhysicsShipLookupMixin {
    @Inject(method = "getSubLevel(Ljava/util/UUID;)Ldev/ryanhcode/sable/sublevel/SubLevel;", at = @At("HEAD"))
    private void clock$observeLookup(CallbackInfoReturnable<?> cir) {
        PhysicsAccessProbe.read(this);
    }
}

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.physics_staff.PhysicsStaffServerHandler", remap = false)
abstract class PhysicsStaffAccessMixin {
    @Inject(method = "get", at = @At("HEAD"))
    private static void clock$staff(ServerLevel level, CallbackInfoReturnable<?> cir) {
        PhysicsAccessProbe.staffRead(level);
    }
}

@Mixin(PlayerList.class)
abstract class PhysicsPlayerLookupMixin {
    @Inject(method = "getPlayer", at = @At("HEAD"))
    private void clock$lookup(UUID id, CallbackInfoReturnable<?> cir) {
        PhysicsAccessProbe.playerRead(id);
    }
}
