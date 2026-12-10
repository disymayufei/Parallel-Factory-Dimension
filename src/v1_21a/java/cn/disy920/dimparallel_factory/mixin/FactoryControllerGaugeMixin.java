package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.logistics.ControllerWork;
import cn.disy920.dimparallel_factory.logistics.CreateOrders;
import com.simibubi.create.content.logistics.packager.InventorySummary;
import com.simibubi.create.content.logistics.packagerLink.LogisticsManager;
import java.util.UUID;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "io.github.nbcss.createfactorycontroller.content.component.gauge.VirtualGaugeBehaviour", remap = false)
abstract class FactoryControllerGaugeMixin {
    @Shadow @Final public UUID networkId;
    @Shadow public ItemStack filter;
    @Shadow public boolean ignoreData;
    @Shadow public int promiseLimit;
    @Shadow private boolean forceClearPromises;
    @Shadow public abstract int getPromised();
    @Shadow public abstract int countLimitedPromises();
    @Shadow private void tickStorageMonitor() { throw new AssertionError(); }
    @Shadow private void tickRequests() { throw new AssertionError(); }

    @Unique private int dimparallel_factory$promises;
    @Unique private int dimparallel_factory$limitedPromises;
    @Unique private boolean dimparallel_factory$checkingOrder;

    @Inject(method = "getRelevantSummary", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$readPublishedStock(CallbackInfoReturnable<InventorySummary> ci) {
        if (ControllerWork.current() != null) {
            // The standard item gauge only reads getItemMap/getCountOf on this published copy.
            ci.setReturnValue(CreateOrders.publishedStock(networkId));
        } else if (dimparallel_factory$checkingOrder) {
            ci.setReturnValue(LogisticsManager.getSummaryOfNetwork(networkId, true));
        }
    }

    @Inject(method = "tickStorageMonitor", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$samplePromises(CallbackInfo ci) {
        // Fluid Logistics stores the fluid identity in the filter's components. Its virtual
        // gauge does not support ignoring them, but the controller can load a saved true flag.
        if (ignoreData && getClass().getName().equals("io.github.nbcss.createfactorycontroller.content.component.gauge.CflFluidGaugeBehaviour")) {
            ignoreData = false;
        }
        var work = ControllerWork.current();
        if (work == null || filter.isEmpty()) {
            return;
        }
        if (forceClearPromises) {
            work.enqueue(this, this::tickStorageMonitor);
            ci.cancel();
        }
        if (work.sampling() || forceClearPromises) {
            work.enqueue(this, this::dimparallel_factory$refreshPromises);
        }
    }

    @Unique
    private void dimparallel_factory$refreshPromises() {
        dimparallel_factory$promises = getPromised();
        dimparallel_factory$limitedPromises = promiseLimit > 0 ? countLimitedPromises() : 0;
    }

    @Inject(method = "getPromised", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$publishedPromises(CallbackInfoReturnable<Integer> ci) {
        if (ControllerWork.current() != null) {
            ci.setReturnValue(dimparallel_factory$promises);
        }
    }

    @Inject(method = "countLimitedPromises", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$publishedLimit(CallbackInfoReturnable<Integer> ci) {
        if (ControllerWork.current() != null) {
            ci.setReturnValue(dimparallel_factory$limitedPromises);
        }
    }

    @Inject(method = "tickRequests", at = @At(value = "INVOKE",
        target = "Lio/github/nbcss/createfactorycontroller/content/component/gauge/VirtualGaugeBehaviour;resetTimer()V"), cancellable = true)
    private void dimparallel_factory$submitDueRequest(CallbackInfo ci) {
        var work = ControllerWork.current();
        if (work != null) {
            work.enqueue(this, () -> {
                // Earlier orders in this same batch may have satisfied this gauge.
                dimparallel_factory$checkingOrder = true;
                try {
                    tickStorageMonitor();
                    tickRequests();
                    dimparallel_factory$refreshPromises();
                } finally {
                    dimparallel_factory$checkingOrder = false;
                }
            });
            ci.cancel();
        }
    }
}
