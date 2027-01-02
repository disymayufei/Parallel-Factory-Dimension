package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.CreateWrenchProtection;
import cn.disy920.dimparallel_factory.factory.permission.FactoryWrenchPickup;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.equipment.wrench.WrenchItem", remap = false)
abstract class CreateWrenchProtectionMixin {
    // Direct item calls (including automation) can bypass RightClickBlock.
    @WrapMethod(method = "useOn", require = 1)
    private InteractionResult dimparallel_factory$beforePickup(UseOnContext context, Operation<InteractionResult> original) {
        if (CreateWrenchProtection.denied(context.getLevel(), context.getPlayer(), context.getClickedPos())) {
            return InteractionResult.FAIL;
        }
        return FactoryWrenchPickup.use(context, () -> original.call(context));
    }

    @WrapOperation(method = "onItemUseOnOther", require = 1, at = @At(value = "INVOKE",
        target = "Ljava/util/List;forEach(Ljava/util/function/Consumer;)V"))
    private void dimparallel_factory$tagDrops(List<ItemStack> drops, Consumer<ItemStack> give, Operation<Void> original,
            @Local(argsOnly = true) UseOnContext context) {
        FactoryWrenchPickup.deliver(context, () -> original.call(drops, give));
    }
}

@Pseudo
@Mixin(targets = "com.simibubi.create.content.equipment.wrench.IWrenchable", remap = false)
interface CreateWrenchableDropsMixin {
    @WrapOperation(method = "onSneakWrenched", require = 1, at = @At(value = "INVOKE",
        target = "Ljava/util/List;forEach(Ljava/util/function/Consumer;)V"))
    private void dimparallel_factory$wrenchDrops(List<ItemStack> drops, Consumer<ItemStack> give, Operation<Void> original,
            @Local(argsOnly = true) UseOnContext context) {
        FactoryWrenchPickup.deliver(context, () -> original.call(drops, give));
    }
}

@Mixin(ItemStack.class)
abstract class CreateWrenchStackMixin {
    @WrapOperation(method = "useOn", require = 1, at = @At(value = "INVOKE", remap = false,
        target = "Lnet/neoforged/neoforge/common/CommonHooks;onPlaceItemIntoWorld(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult dimparallel_factory$afterSnapshots(UseOnContext context, Operation<InteractionResult> original) {
        if (!CreateWrenchProtection.isWrench(context.getItemInHand())) {
            return original.call(context);
        }
        return FactoryWrenchPickup.use(context, () -> original.call(context));
    }
}
