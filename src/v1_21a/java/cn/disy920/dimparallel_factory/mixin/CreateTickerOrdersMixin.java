package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.logistics.CreateOrders;
import com.simibubi.create.content.logistics.packager.IdentifiedInventory;
import com.simibubi.create.content.logistics.packager.InventorySummary;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour.RequestType;
import com.simibubi.create.content.logistics.stockTicker.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = StockCheckingBlockEntity.class, remap = false)
abstract class CreateTickerOrdersMixin {
    @ModifyArg(method = "getRecentSummary", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/logistics/packagerLink/LogisticsManager;getSummaryOfNetwork(Ljava/util/UUID;Z)Lcom/simibubi/create/content/logistics/packager/InventorySummary;"), index = 1)
    private boolean dimparallel_factory$useAccurateTerminalStock(boolean accurate) {
        // The stock response packet uses this getter. Keep the ticker's own link-count update.
        return accurate || ((Object)this instanceof StockTickerBlockEntity ticker
            && ticker.getLevel() instanceof net.minecraft.server.level.ServerLevel level
            && DimensionTickCoordinator.isEnabled() && !DimensionTickCoordinator.isParallelThread()
            && level.getServer().isSameThread());
    }

    @Inject(method = {"getRecentSummary", "getAccurateSummary"}, at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$readSnapshot(CallbackInfoReturnable<InventorySummary> ci) {
        if (CreateOrders.active() && DimensionTickCoordinator.isParallelThread()
                && (Object)this instanceof StockCheckingBlockEntity device
                && (device instanceof StockTickerBlockEntity || device instanceof com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterBlockEntity)) {
            ci.setReturnValue(CreateOrders.workerSnapshot(device.behaviour.freqId));
        }
    }

    @Inject(method = "broadcastPackageRequest(Lcom/simibubi/create/content/logistics/packagerLink/LogisticallyLinkedBehaviour$RequestType;Lcom/simibubi/create/content/logistics/stockTicker/PackageOrderWithCrafts;Lcom/simibubi/create/content/logistics/packager/IdentifiedInventory;Ljava/lang/String;)Z",
        at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$workerOrder(RequestType type, PackageOrderWithCrafts order, IdentifiedInventory excluded,
            String address, CallbackInfoReturnable<Boolean> ci) {
        if (CreateOrders.active() && DimensionTickCoordinator.isParallelThread()
                && (Object)this instanceof StockTickerBlockEntity ticker) {
            if (type == RequestType.PLAYER && excluded == null) {
                ci.setReturnValue(CreateOrders.submit(ticker, order, address, null));
            } else {
                // An addon requested synchronous semantics. Reserve its providers for subsequent retries.
                var level = (net.minecraft.server.level.ServerLevel)ticker.getLevel();
                cn.disy920.dimparallel_factory.core.CreateLogisticsRoutes.LOADED.update(ticker.behaviour, level, ticker.behaviour.freqId, false);
                var providers = com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour.getAllPresent(ticker.behaviour.freqId, true);
                if (providers.stream().anyMatch(p -> p.getWorld() != level && !DimensionTickCoordinator.hasLogisticsAccess(p.getWorld()))) {
                    ci.setReturnValue(false);
                }
            }
        }
    }
}
