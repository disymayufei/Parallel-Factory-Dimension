package cn.disy920.dimparallel_factory.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Run after the optional LazyTick handlers have been merged. */
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.crafter.RecipeGridHandler", priority = 1900, remap = false)
abstract class LazyCrafterLookupMixin {}
