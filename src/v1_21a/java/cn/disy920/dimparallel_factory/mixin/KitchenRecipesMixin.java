package cn.disy920.dimparallel_factory.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Apply to the two recipe collections merged by the optional Extra Delight integration. */
@Pseudo
@Mixin(targets = "com.simibubi.create.foundation.recipe.RecipeFinder", priority = 1900, remap = false)
abstract class KitchenRecipesMixin {}
