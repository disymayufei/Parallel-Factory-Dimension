package cn.disy920.dimparallel_factory.mixin;

import net.minecraft.world.entity.ambient.Bat;
import org.spongepowered.asm.mixin.Mixin;

/** The optional ModernFix redirect is merged first. The plugin guards just its clock/date pair. */
@Mixin(value = Bat.class, priority = 1900, remap = false)
abstract class ModernFixBatDateMixin {
}
