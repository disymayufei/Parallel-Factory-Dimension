package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

@Pseudo
@Mixin(targets = "com.hlysine.create_power_loader.content.ChunkLoadManager", remap = false)
abstract class PowerLoaderMixin {
    // The original callback drains a server-wide queue and touches tickets in other levels.
    // Preserve its invocation count, but wait for the existing server-side barrier.
    @WrapMethod(method = "onServerWorldTick", require = 0)
    private static void dimparallel_factory$drain(LevelTickEvent.Pre event, Operation<Void> original) {
        if (DimensionTickCoordinator.isParallelThread()) {
            DimensionTickCoordinator.deferToServerThread(() -> original.call(event));
        } else {
            original.call(event);
        }
    }
}
