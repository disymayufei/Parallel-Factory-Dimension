package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.freight.FreightNetwork;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
abstract class FreightSaveMixin {
    @Inject(method = "stopServer", at = @At("RETURN"))
    private void dimparallel_factory$freightSaved(CallbackInfo ci) {
        var network = FreightNetwork.get((MinecraftServer)(Object)this);
        if (network != null) {
            network.savedOnStop();
        }
    }
}
