package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryLevelData;
import cn.disy920.dimparallel_factory.factory.FactoryPhysicsPolicy;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.concurrent.locks.ReentrantLock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;

/** 避免多个维度工作线程同时执行 Sable 的服务端物理更新。 */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer", remap = false)
public abstract class SableServerTickMixin {
    @Unique private static final ReentrantLock dimparallel_factory$sableTickLock = new ReentrantLock(true);

    @WrapMethod(method = "tick", remap = false)
    private void dimparallel_factory$serializeSableTick(Operation<Void> original) {
        var container = (ServerSubLevelContainer)(Object)this;
        var level = container.getLevel();
        if (level.getLevelData() instanceof FactoryLevelData factory) {
            boolean skip = FactoryPhysicsPolicy.disabled(level);
            factory.skippingPhysics(skip);
            if (skip) {
                // Sable 2.0.6: keep plot lighting, removals and player tracking on the
                // owning dimension, without dispatching the physics observer.
                for (Object plot : container.getAllSubLevels()) {
                    ((SableBoundsAccessor) plot).dimparallel_factory$tickPlot();
                }
                container.processSubLevelRemovals();
                container.trackingSystem().tick(container);
                container.getHoldingChunkMap().processChanges();
                return;
            }
        }
        if (cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.isEnabled()) {
            var timings = cn.disy920.dimparallel_factory.core.BlockEntityProfile.currentTimings();
            if (timings != null) {
                timings.enter(cn.disy920.dimparallel_factory.factory.performance.DimensionTimings.Kind.LOCK);
            }
            boolean acquired = false;
            try {
                try {
                    IndependentFactories.lockPhysics(dimparallel_factory$sableTickLock);
                    acquired = true;
                } finally {
                    if (timings != null) {
                        timings.exit();
                    }
                }
                original.call();
            } finally {
                if (acquired) {
                    dimparallel_factory$sableTickLock.unlock();
                }
            }
        } else {
            original.call();
        }
    }
}
