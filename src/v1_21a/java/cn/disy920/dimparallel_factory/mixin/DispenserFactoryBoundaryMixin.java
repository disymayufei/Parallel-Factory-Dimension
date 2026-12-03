package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.FactoryBoundary;
import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DispenserBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 保留发射器正常弹出物品的行为，同时拦截会影响工厂区域的特殊发射动作。 */
@Mixin(DispenserBlock.class)
public abstract class DispenserFactoryBoundaryMixin {
    @WrapOperation(method = "dispenseFrom", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/core/dispenser/DispenseItemBehavior;dispense(Lnet/minecraft/core/dispenser/BlockSource;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack dimparallel_factory$protectBoundary(DispenseItemBehavior behavior, BlockSource source,
            ItemStack stack, Operation<ItemStack> original) {
        BlockPos from = source.pos();
        BlockPos target = from.relative(source.state().getValue(DispenserBlock.FACING));
        if (behavior.getClass() != DefaultDispenseItemBehavior.class
                && FactoryBoundary.incoming(from.getX(), from.getZ(), target.getX(), target.getZ())
                && !FactoryProtection.permitsEnvironment(source.level(), "dispenser")) {
            return stack;
        }
        return original.call(behavior, source, stack);
    }
}
