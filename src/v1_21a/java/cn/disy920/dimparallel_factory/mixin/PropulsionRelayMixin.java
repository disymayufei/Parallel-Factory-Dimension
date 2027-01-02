package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.LevelBatches;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.propulsionteam.propulsionsimulated.content.cable.relay.CableRelayBlock", remap = false)
abstract class PropulsionRelayMixin {
    private static final String FLAG = "Ldev/propulsionteam/propulsionsimulated/content/cable/relay/CableRelayBlock;clusterUpdateInProgress:Z";

    @ModifyExpressionValue(method = "neighborChanged", require = 1,
        at = @At(value = "FIELD", target = FLAG, opcode = Opcodes.GETSTATIC))
    private boolean dimparallel_factory$neighbor(boolean original) {
        return dimparallel_factory$busy(original);
    }

    @ModifyExpressionValue(method = "updateCluster", require = 1,
        at = @At(value = "FIELD", target = FLAG, opcode = Opcodes.GETSTATIC))
    private static boolean dimparallel_factory$busy(boolean original) {
        var batch = LevelBatches.worker();
        return batch == null ? original : batch.updatingRelay;
    }

    @WrapOperation(method = "updateCluster", require = 2,
        at = @At(value = "FIELD", target = FLAG, opcode = Opcodes.PUTSTATIC))
    private static void dimparallel_factory$setBusy(boolean busy, Operation<Void> original) {
        var batch = LevelBatches.worker();
        if (batch == null) {
            original.call(busy);
        } else {
            batch.updatingRelay = busy;
        }
    }
}
