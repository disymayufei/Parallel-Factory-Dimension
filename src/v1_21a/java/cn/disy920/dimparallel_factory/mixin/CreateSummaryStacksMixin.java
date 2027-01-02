package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.logistics.BigItemStack;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

// getStacksByCount assigns the list before populating and sorting it. Readers share the same summary.
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packager.InventorySummary", remap = false)
abstract class CreateSummaryStacksMixin {
    @WrapMethod(method = "getCountOf")
    private int dimparallel_factory$count(ItemStack stack, Operation<Integer> original) {
        synchronized (this) {
            return original.call(stack);
        }
    }

    @WrapMethod(method = {"getStacks", "getStacksByCount"})
    private List<BigItemStack> dimparallel_factory$readStacks(Operation<List<BigItemStack>> original) {
        synchronized (this) {
            return original.call();
        }
    }
}
