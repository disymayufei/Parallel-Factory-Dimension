package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.PatternLoad;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.schematics.SchematicPrinter", priority = 1900, remap = false)
abstract class PatternSchematicPrinterMixin {
    @WrapMethod(method = "loadSchematic", require = 1)
    private void dimparallel_factory$printer(ItemStack stack, Level level, boolean creative, Operation<Void> original) {
        PatternLoad.during(() -> original.call(stack, level, creative));
    }
}
