package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.logistics.ControllerWork;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.UUID;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "io.github.nbcss.createfactorycontroller.content.production.ProductionOrderManager", remap = false)
abstract class FactoryControllerDemandMixin {
    @WrapMethod(method = "externalDemand(Lnet/minecraft/world/level/Level;Ljava/util/UUID;Ljava/util/UUID;)I")
    private static int dimparallel_factory$readExternalOrders(Level level, UUID network, UUID gauge, Operation<Integer> read) {
        var work = ControllerWork.current();
        if (work == null) {
            return read.call(level, network, gauge);
        }
        return work.externalDemand(network, gauge, () -> read.call(level, network, gauge));
    }
}
