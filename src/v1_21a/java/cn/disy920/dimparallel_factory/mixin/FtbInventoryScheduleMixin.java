package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Unique;

@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbquests.util.DeferredInventoryDetection", remap = false)
abstract class FtbInventoryScheduleMixin {
    @Unique private static final Object dimparallel_factory$scheduleLock = new Object();

    // tick() reads on the server thread outside worker ticks.
    @WrapMethod(method = "scheduleInventoryCheck", require = 0)
    private static void dimparallel_factory$schedule(ServerPlayer player, int delay, Operation<Void> original) {
        synchronized (dimparallel_factory$scheduleLock) {
            original.call(player, delay);
        }
    }
}
