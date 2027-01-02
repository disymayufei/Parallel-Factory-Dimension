package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.freight.FreightBelts;
import cn.disy920.dimparallel_factory.freight.TerminalEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = InvManipulationBehaviour.class, remap = false)
abstract class CreateFreightInsertMixin {
    // A nested capability query or an addon callback during checkForFunnels is not
    // authorization to withdraw a belt item. Bind only the actual direct insert call.
    @WrapOperation(method = "insert", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/items/ItemHandlerHelper;insertItemStacked(Lnet/neoforged/neoforge/items/IItemHandler;Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack dimparallel_factory$directInsert(IItemHandler handler, ItemStack stack,
                                                       boolean simulate, Operation<ItemStack> original) {
        if (!simulate && handler instanceof TerminalEntity terminal) {
            var scope = FreightBelts.current();
            if (scope != null && scope.bind(this, terminal, stack)) {
                try {
                    return original.call(handler, stack, false);
                } finally {
                    scope.unbind();
                }
            }
        }
        return original.call(handler, stack, simulate);
    }
}
