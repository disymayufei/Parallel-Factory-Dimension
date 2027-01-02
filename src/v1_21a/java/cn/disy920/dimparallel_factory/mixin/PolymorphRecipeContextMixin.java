package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.MachineRecipeContext;
import cn.disy920.dimparallel_factory.core.RecipeContextSlot;
import net.minecraft.world.item.crafting.RecipeManager;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Polymorph 1.1.0 shares a RecipeManager between dimensions. Every bound ticker
 * sets and clears its context, even if that machine never looks up a recipe.
 * Preserve the API's single slot per manager but keep it local to each thread.
 */
@Mixin(RecipeManager.class)
abstract class PolymorphRecipeContextMixin implements MachineRecipeContext {
    @Unique private final ThreadLocal<Object> dimparallel_factory$recipeContext = new RecipeContextSlot();

    @Redirect(method = "polymorph$getContext()Ljava/lang/Object;", require = 1, remap = false,
        at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/world/item/crafting/RecipeManager;polymorph$context:Ljava/lang/Object;"))
    private @Nullable Object dimparallel_factory$getRecipeContext(RecipeManager manager) {
        return dimparallel_factory$recipeContext.get();
    }

    @Redirect(method = "polymorph$setContext(Ljava/lang/Object;)V", require = 1, remap = false,
        at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
            target = "Lnet/minecraft/world/item/crafting/RecipeManager;polymorph$context:Ljava/lang/Object;"))
    private void dimparallel_factory$setRecipeContext(RecipeManager manager, @Nullable Object value) {
        // Keep the empty slot between ticks. remove() would allocate a new entry per machine.
        dimparallel_factory$recipeContext.set(value);
    }

    @Override
    public void dimparallel_factory$clearFailedMachine(Object machine) {
        if (dimparallel_factory$recipeContext.get() == machine) {
            dimparallel_factory$recipeContext.set(null);
        }
    }
}
