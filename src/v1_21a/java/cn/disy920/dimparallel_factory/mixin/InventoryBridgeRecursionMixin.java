package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.FilmBudgetPreview;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** A bridge loop is a property of the current call chain, not of the whole JVM. */
@Pseudo
@Mixin(targets = "com.hlysine.create_connected.content.inventorybridge.InventoryBridgeBlockEntity$InventoryBridgeHandler",
    remap = false)
abstract class InventoryBridgeRecursionMixin implements FilmBudgetPreview.Bridge {
    @Unique private static final ThreadLocal<Boolean> dimparallel_factory$inBridge = new ThreadLocal<>();

    @Redirect(method = "preventRecursion", require = 1, allow = 1, at = @At(value = "FIELD",
        target = "Lcom/hlysine/create_connected/content/inventorybridge/InventoryBridgeBlockEntity$InventoryBridgeHandler;inRecursion:Z",
        opcode = Opcodes.GETSTATIC))
    private boolean dimparallel_factory$readRecursion() {
        return dimparallel_factory$inBridge.get() == Boolean.TRUE;
    }

    // Preserve both upstream exits, including the exceptional one. Keep the empty
    // thread-local entry, as one inventory scan can visit thousands of slots.
    @Redirect(method = "preventRecursion", require = 3, allow = 3, at = @At(value = "FIELD",
        target = "Lcom/hlysine/create_connected/content/inventorybridge/InventoryBridgeBlockEntity$InventoryBridgeHandler;inRecursion:Z",
        opcode = Opcodes.PUTSTATIC))
    private void dimparallel_factory$writeRecursion(boolean active) {
        dimparallel_factory$inBridge.set(active ? Boolean.TRUE : null);
    }
}
