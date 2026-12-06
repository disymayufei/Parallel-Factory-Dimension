package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.freight.FreightNetwork;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
abstract class FreightSaveMixin {
    @WrapMethod(method = "saveEverything")
    private boolean dimparallel_factory$confirmFullSave(boolean quiet, boolean flush, boolean force, Operation<Boolean> save) {
        var server = (MinecraftServer)(Object)this;
        var network = FreightNetwork.get(server);
        boolean coversWorlds = flush && network != null;
        if (coversWorlds && !force) {
            for (var level : server.getAllLevels()) {
                if (level.noSave) {
                    coversWorlds = false;
                    break;
                }
            }
        }
        var epoch = coversWorlds ? network.beforeFullSave() : null;
        boolean success = save.call(quiet, flush, force);
        if (success && epoch != null) {
            network.afterFullSave(epoch);
        }
        return success;
    }

    @Inject(method = "stopServer", at = @At("RETURN"))
    private void dimparallel_factory$freightSaved(CallbackInfo ci) {
        var network = FreightNetwork.get((MinecraftServer)(Object)this);
        if (network != null) {
            network.savedOnStop();
        }
    }
}
