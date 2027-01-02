package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.LevelBatches;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.world.level.Level;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Bakeries 1.0.1 uses one static offset for all fermentation boxes. Keep its initial value until refresh. */
@Pseudo
@Mixin(targets = "com.renyigesai.bakeries.common.blocks.fermentation_box.FermentationBoxBlockEntity", remap = false)
abstract class BakeriesTemperatureMixin {
    @WrapOperation(method = "refreshTemperature", require = 1, at = @At(value = "INVOKE",
        target = "Lcom/renyigesai/bakeries/BakeriesMod;refreshFloatingTemperature()V"))
    private void dimparallel_factory$refresh(Operation<Void> original, @Local(argsOnly = true) Level level) {
        if (DimensionTickCoordinator.isEnabled() && level instanceof LevelBatches.Owner owner) {
            owner.dimparallel_factory$batches().fermentationOffset = ThreadLocalRandom.current().nextInt(-5, 10);
        } else {
            original.call();
        }
    }

    @WrapOperation(method = "getNowTemperature", require = 3, at = @At(value = "FIELD", opcode = Opcodes.GETSTATIC,
        target = "Lcom/renyigesai/bakeries/BakeriesMod;floatingTemperature:I"))
    private int dimparallel_factory$offset(Operation<Integer> original, @Local(argsOnly = true) Level level) {
        if (DimensionTickCoordinator.isEnabled() && level instanceof LevelBatches.Owner owner) {
            Integer offset = owner.dimparallel_factory$batches().fermentationOffset;
            if (offset != null) {
                return offset;
            }
        }
        return original.call();
    }
}
