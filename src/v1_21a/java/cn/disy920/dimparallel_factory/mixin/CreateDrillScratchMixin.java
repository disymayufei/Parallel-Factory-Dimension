package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.simibubi.create.content.kinetics.drill.CobbleGenLevel;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.drill.CobbleGenOptimisation", remap = false)
abstract class CreateDrillScratchMixin {
    private static final String CACHE = "Lcom/simibubi/create/content/kinetics/drill/CobbleGenOptimisation;cachedLevel:Lcom/simibubi/create/content/kinetics/drill/CobbleGenLevel;";

    // Each interaction writes to blocksAdded, reads its result and clears the temporary world.
    // A nested interaction on the same worker must not clear its caller's result either.
    @WrapOperation(method = "determineOutput", require = 1, at = @At(value = "FIELD", target = CACHE, opcode = Opcodes.GETSTATIC))
    private static CobbleGenLevel dimparallel_factory$read(Operation<CobbleGenLevel> original,
            @Share("drill") LocalRef<CobbleGenLevel> local) {
        return DimensionTickCoordinator.isParallelThread() ? local.get() : original.call();
    }

    @WrapOperation(method = "determineOutput", require = 1, at = @At(value = "FIELD", target = CACHE, opcode = Opcodes.PUTSTATIC))
    private static void dimparallel_factory$write(CobbleGenLevel value, Operation<Void> original,
            @Share("drill") LocalRef<CobbleGenLevel> local) {
        if (DimensionTickCoordinator.isParallelThread()) {
            local.set(value);
        } else {
            original.call(value);
        }
    }
}
