package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.CreateLogisticsEndpoint;
import cn.disy920.dimparallel_factory.core.CreateLogisticsRoutes;
import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.performance.FactoryHeatControl;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.logistics.packager.InventorySummary;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.Objects;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour", remap = false)
abstract class CreateLogisticsLinkMixin implements CreateLogisticsEndpoint {
    @Shadow public UUID freqId;
    @Shadow private boolean global;
    @Shadow public int redstonePower;
    @Unique private UUID dimparallel_factory$lastNetwork;

    // Two packagers can observe the same remaining quantity before either subtracts it.
    @WrapOperation(method = "deductFromAccurateSummary", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/content/logistics/packager/InventorySummary;add(Lnet/minecraft/world/item/ItemStack;I)V"))
    private void dimparallel_factory$deduct(InventorySummary summary, ItemStack item, int delta, Operation<Void> original) {
        synchronized (summary) {
            int remaining = Math.max(0, summary.getCountOf(item));
            original.call(summary, item, Math.max(delta, -remaining));
        }
    }

    @Inject(method = "getAllPresent(Ljava/util/UUID;ZZ)Ljava/util/Collection;", at = @At("HEAD"))
    private static void dimparallel_factory$takeSuppliers(UUID network, boolean sorted, boolean clientSide,
            CallbackInfoReturnable<Collection<LogisticallyLinkedBehaviour>> ci) {
        if (!clientSide) {
            IndependentFactories.acquireSuppliers(network);
        }
    }

    @Inject(method = "getAllPresent(Ljava/util/UUID;ZZ)Ljava/util/Collection;", at = @At("RETURN"), cancellable = true)
    private static void dimparallel_factory$includeLoadedSuppliers(UUID network, boolean sorted, boolean clientSide,
            CallbackInfoReturnable<Collection<LogisticallyLinkedBehaviour>> ci) {
        if (clientSide || !DimensionTickCoordinator.isEnabled()) {
            return;
        }
        var tracked = CreateLogisticsRoutes.LOADED.suppliers(network);
        if (tracked.isEmpty()) {
            return;
        }
        var present = ci.getReturnValue();
        Collection<LogisticallyLinkedBehaviour> seen = tracked.size() == 1 ? present : new HashSet<>(present);
        List<LogisticallyLinkedBehaviour> merged = null;
        for (Object token : tracked) {
            if (token instanceof LogisticallyLinkedBehaviour link && !seen.contains(link) && network.equals(link.freqId)
                    && link.redstonePower != 15 && LogisticallyLinkedBehaviour.isValidLink(link)
                    && !FactoryHeatControl.blocksFreight(link.getWorld())) {
                if (merged == null) {
                    merged = new ArrayList<>(present);
                }
                merged.add(link);
            }
        }
        if (merged != null) {
            if (sorted) {
                merged.sort(Comparator.comparingInt(link -> link.redstonePower));
            }
            ci.setReturnValue(List.copyOf(merged));
        }
    }

    @Inject(method = {"initialize", "redstonePowerChanged"}, at = @At("RETURN"))
    private void dimparallel_factory$trackFrequency(CallbackInfo ci) {
        dimparallel_factory$lastNetwork = global && redstonePower == 15 ? null : freqId;
        dimparallel_factory$publishRoute(dimparallel_factory$lastNetwork);
    }

    @Unique
    private void dimparallel_factory$publishRoute(UUID network) {
        var link = (com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour)(Object)this;
        if (!global && (link.blockEntity.getClass() == com.simibubi.create.content.logistics.stockTicker.StockTickerBlockEntity.class
                || link.blockEntity.getClass() == com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterBlockEntity.class)
                && !cn.disy920.dimparallel_factory.core.CreateLogisticsRoutes.LOADED.contains(this)) {
            // Stock tickers read published snapshots and submit player orders to the server.
            return;
        }
        dimparallel_factory$updateEndpoint(network, global);
    }

    @Inject(method = "lazyTick", at = @At("RETURN"))
    private void dimparallel_factory$checkFrequency(CallbackInfo ci) {
        UUID network = global && redstonePower == 15 ? null : freqId;
        if (!Objects.equals(network, dimparallel_factory$lastNetwork)) {
            dimparallel_factory$lastNetwork = network;
            dimparallel_factory$publishRoute(network);
        }
    }
}
