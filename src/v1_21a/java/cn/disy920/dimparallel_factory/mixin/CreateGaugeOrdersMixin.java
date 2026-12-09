package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.logistics.*;
import com.google.common.collect.Multimap;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.packager.*;
import com.simibubi.create.content.logistics.packagerLink.*;
import com.simibubi.create.content.logistics.stockTicker.PackageOrderWithCrafts;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.UUID;

@Mixin(value = FactoryPanelBehaviour.class, remap = false)
abstract class CreateGaugeOrdersMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$defer(CallbackInfo ci) {
        var panel = (FactoryPanelBehaviour)(Object)this;
        if (CreateOrders.active() && panel.active && panel.getWorld() instanceof ServerLevel && GaugeOrders.shouldDefer()) {
            GaugeOrders.defer(panel);
            ci.cancel();
        }
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/logistics/factoryBoard/FactoryPanelBehaviour;tickRequests()V"))
    private void dimparallel_factory$transaction(FactoryPanelBehaviour panel, Operation<Void> original) {
        if (CreateOrders.active() && panel.getWorld() instanceof ServerLevel && panel.active) {
            GaugeOrders.run(panel, () -> original.call(panel));
        } else {
            original.call(panel);
        }
    }

    @Redirect(method = "getRelevantSummary", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/logistics/packagerLink/LogisticsManager;getSummaryOfNetwork(Ljava/util/UUID;Z)Lcom/simibubi/create/content/logistics/packager/InventorySummary;"))
    private InventorySummary dimparallel_factory$stock(UUID network, boolean accurate) {
        if (CreateOrders.active() && DimensionTickCoordinator.isParallelThread() && GaugeOrders.shouldDefer()) { return CreateOrders.workerSnapshot(network); }
        return LogisticsManager.getSummaryOfNetwork(network, accurate);
    }

    @Redirect(method = "tickRequests", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/logistics/packagerLink/LogisticsManager;findPackagersForRequest(Ljava/util/UUID;Lcom/simibubi/create/content/logistics/stockTicker/PackageOrderWithCrafts;Lcom/simibubi/create/content/logistics/packager/IdentifiedInventory;Ljava/lang/String;)Lcom/google/common/collect/Multimap;"))
    private Multimap<PackagerBlockEntity,PackagingRequest> dimparallel_factory$plan(UUID network, PackageOrderWithCrafts order,
            IdentifiedInventory excluded, String address) {
        var tx = GaugeOrders.current();
        return tx == null ? LogisticsManager.findPackagersForRequest(network, order, excluded, address) : tx.plan(network, order, excluded, address);
    }

    @Redirect(method = "tickRequests", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/logistics/packagerLink/LogisticsManager;performPackageRequests(Lcom/google/common/collect/Multimap;)V"))
    private void dimparallel_factory$dispatch(Multimap<PackagerBlockEntity, PackagingRequest> plan) {
        var tx = GaugeOrders.current();
        if (tx == null) { LogisticsManager.performPackageRequests(plan); }
        else { tx.perform(); }
    }

    @Inject(method = "tickRequests", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/logistics/packagerLink/GlobalLogisticsManager;getQueuedPromises(Ljava/util/UUID;)Lcom/simibubi/create/content/logistics/packagerLink/RequestPromiseQueue;"), cancellable = true)
    private void dimparallel_factory$guardPromise(CallbackInfo ci) {
        var tx = GaugeOrders.current();
        if (tx != null && !tx.full()) { ci.cancel(); }
    }

    @Redirect(method = "tryRestock", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/logistics/packagerLink/LogisticsManager;broadcastPackageRequest(Ljava/util/UUID;Lcom/simibubi/create/content/logistics/packagerLink/LogisticallyLinkedBehaviour$RequestType;Lcom/simibubi/create/content/logistics/stockTicker/PackageOrderWithCrafts;Lcom/simibubi/create/content/logistics/packager/IdentifiedInventory;Ljava/lang/String;)Z"))
    private boolean dimparallel_factory$restock(UUID network, LogisticallyLinkedBehaviour.RequestType type,
            PackageOrderWithCrafts order, IdentifiedInventory excluded, String address) {
        var tx = GaugeOrders.current();
        return tx == null ? LogisticsManager.broadcastPackageRequest(network, type, order, excluded, address) : tx.restock(network, order, excluded, address);
    }

    @WrapOperation(method = {"tickRequests", "tryRestock"}, at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/logistics/factoryBoard/FactoryPanelBehaviour;sendEffect(Lcom/simibubi/create/content/logistics/factoryBoard/FactoryPanelPosition;Z)V"))
    private void dimparallel_factory$effect(FactoryPanelBehaviour panel, com.simibubi.create.content.logistics.factoryBoard.FactoryPanelPosition from,
            boolean success, Operation<Void> original) {
        var tx = GaugeOrders.current();
        if (tx != null && success) { tx.successEffect(() -> original.call(panel, from, true)); }
        else { original.call(panel, from, success); }
    }

    @WrapOperation(method = {"tryRestock", "tickRequests"}, at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/logistics/packagerLink/RequestPromiseQueue;add(Lcom/simibubi/create/content/logistics/packagerLink/RequestPromise;)V"))
    private void dimparallel_factory$actualPromise(RequestPromiseQueue queue, RequestPromise promise, Operation<Void> original) {
        var tx = GaugeOrders.current();
        if (tx == null) { original.call(queue, promise); }
        else { tx.promise(queue, promise); }
    }
}
