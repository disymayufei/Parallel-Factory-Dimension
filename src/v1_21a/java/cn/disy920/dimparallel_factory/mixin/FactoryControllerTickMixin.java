package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.logistics.ControllerWork;
import cn.disy920.dimparallel_factory.logistics.CreateOrders;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.*;

@Pseudo
@Mixin(targets = "io.github.nbcss.createfactorycontroller.content.block.FactoryControllerBlockEntity", remap = false)
abstract class FactoryControllerTickMixin {
    @Shadow @Final public Map<?, ?> components;
    @Unique private ControllerWork dimparallel_factory$work;
    @Unique private static final String ITEM_GAUGE =
        "io.github.nbcss.createfactorycontroller.content.component.gauge.VirtualGaugeBehaviour";

    @WrapMethod(method = "tick()V")
    private void dimparallel_factory$tickController(Operation<Void> original) {
        var controller = (SmartBlockEntity)(Object)this;
        if (!DimensionTickCoordinator.shouldDeferToServerThread() || !(controller.getLevel() instanceof ServerLevel level)) {
            original.call();
            return;
        }
        // Fluid and third-party components can implement their own global network access.
        if (!CreateOrders.processing() || components.values().stream().anyMatch(c -> !c.getClass().getName().equals(ITEM_GAUGE))) {
            DimensionTickCoordinator.deferToServerThread(() -> {
                if (ControllerWork.installed(level, controller)) {
                    controller.tick();
                }
            });
            return;
        }
        if (dimparallel_factory$work == null) {
            dimparallel_factory$work = new ControllerWork(controller, components);
        }
        dimparallel_factory$work.tick(level, () -> original.call());
    }

    @WrapMethod(method = {"refreshMissingLinks", "heartbeatOrderableGauges", "syncMenuToPlayers"})
    private void dimparallel_factory$sharedBookkeeping(Operation<Void> original) {
        var work = ControllerWork.current();
        if (work == null) {
            original.call();
        } else {
            work.enqueue(null, () -> original.call());
        }
    }
}
