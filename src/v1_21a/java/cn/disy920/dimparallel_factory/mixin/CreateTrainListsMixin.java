package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.trains.entity.Train;
import java.util.UUID;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.trains.GlobalRailwayManager", remap = false)
abstract class CreateTrainListsMixin {
    // Moving and waiting lists are consumed by the overworld tick, outside the worker phase.
    @WrapMethod(method = "addTrain")
    private void dimparallel_factory$addTrain(Train train, Operation<Void> original) {
        synchronized (this) {
            original.call(train);
        }
    }

    @WrapMethod(method = "removeTrain")
    private void dimparallel_factory$removeTrain(UUID id, Operation<Void> original) {
        synchronized (this) {
            original.call(id);
        }
    }
}
