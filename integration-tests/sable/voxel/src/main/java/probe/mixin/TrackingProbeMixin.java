package probe.mixin;

import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import probe.TrackingProbe;

@Mixin(PlayerList.class)
abstract class TrackingProbeMixin {
    @Inject(method = "getPlayer", at = @At("HEAD"))
    private void probe$lookup(UUID id, CallbackInfoReturnable<ServerPlayer> cir) {
        TrackingProbe.lookup(id);
    }
}
