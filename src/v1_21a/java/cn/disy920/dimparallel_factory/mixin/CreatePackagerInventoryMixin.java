package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.logistics.DimensionInventoryIdentifier;
import cn.disy920.dimparallel_factory.logistics.CreateOrders;
import cn.disy920.dimparallel_factory.logistics.PackingInbox;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.logistics.packager.InventorySummary;
import com.simibubi.create.content.logistics.packager.IdentifiedInventory;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PackagerBlockEntity.class, remap = false)
abstract class CreatePackagerInventoryMixin {
    @WrapOperation(method = "getAvailableItems", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/logistics/packager/PackagerBlockEntity;submitNewArrivals(Lcom/simibubi/create/content/logistics/packager/InventorySummary;Lcom/simibubi/create/content/logistics/packager/InventorySummary;)V"))
    private void dimparallel_factory$publishArrivals(PackagerBlockEntity packager, InventorySummary previous,
            InventorySummary current, Operation<Void> original) {
        boolean worker = cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.isSimulatingOnWorker();
        if (!PackingInbox.draining() && !cn.disy920.dimparallel_factory.logistics.GaugeOrders.evaluatingLocally()
                && !(worker && CreateOrders.processing())) {
            original.call(packager, previous, current);
            return;
        }
        if (previous == null || current.isEmpty()) { return; }
        var added = new InventorySummary();
        for (var stack : current.getStacks()) {
            int increase = stack.count - previous.getCountOf(stack.stack);
            if (increase > 0) { added.add(stack.stack.copy(), increase); }
        }
        if (added.isEmpty()) { return; }
        PackingInbox.publishArrivals(() -> {
            if (!packager.isRemoved()) { original.call(packager, new InventorySummary(), added); }
        });
    }

    @Inject(method = "isTargetingSameInventory", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$checkDimension(IdentifiedInventory other, CallbackInfoReturnable<Boolean> ci) {
        // Create's local contains(BlockFace) check has no level argument.
        if (other != null && other.identifier() instanceof DimensionInventoryIdentifier id) {
            var level = ((PackagerBlockEntity)(Object)this).getLevel();
            if (level == null || !id.dimension().equals(level.dimension())) {
                ci.setReturnValue(false);
            }
        }
    }
}
