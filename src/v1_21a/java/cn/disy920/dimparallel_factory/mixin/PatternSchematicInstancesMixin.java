package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.PatternLoad;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.createmod.catnip.levelWrappers.SchematicLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.schematics.SchematicInstances", priority = 1900, remap = false)
abstract class PatternSchematicInstancesMixin {
    @WrapMethod(method = "loadWorld", require = 1)
    private static SchematicLevel dimparallel_factory$instances(Level level, ItemStack stack, Operation<SchematicLevel> original) {
        return PatternLoad.during(() -> original.call(level, stack));
    }
}
