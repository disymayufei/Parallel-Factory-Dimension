package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.freight.CreateBeltSource;
import cn.disy920.dimparallel_factory.freight.FreightBelts;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.kinetics.belt.transport.BeltFunnelInteractionHandler;
import com.simibubi.create.content.kinetics.belt.transport.BeltInventory;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = BeltFunnelInteractionHandler.class, remap = false)
abstract class CreateFreightFunnelMixin {
    // Wrap the whole method, including CreateLazyTick's cancellable HEAD replacement.
    // Let Create decide crossing, redstone, filters and whether to attempt insertion.
    @WrapMethod(method = "checkForFunnels")
    private static boolean dimparallel_factory$rememberSource(BeltInventory inventory, TransportedItemStack item,
                                                            float next, Operation<Boolean> original) {
        var scope = FreightBelts.current();
        if (scope == null) {
            return original.call(inventory, item, next);
        }
        if (scope.inFunnel()) {
            // A nested call invalidates the origin of any further insert on this stack.
            scope.leave();
            return original.call(inventory, item, next);
        }
        scope.enter(CreateBeltSource.PROBE, inventory, item);
        try {
            return original.call(inventory, item, next);
        } finally {
            scope.leave();
        }
    }
}
