package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.SableStepChanges;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.api.physics.PhysicsPipelineBody;
import it.unimi.dsi.fastutil.objects.ReferenceList;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Both Sable wakeup queues must describe the same scene, including callbacks from native threads. */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline", remap = false)
abstract class SableRapierWakeMixin implements SableStepChanges.Pipeline {
    @Shadow @Final private ReferenceList<PhysicsPipelineBody> queuedWakeUps;
    @Unique private volatile boolean dimparallel_factory$stepping;

    @Override
    public boolean dimparallel_factory$inPhysicsTick() {
        return dimparallel_factory$stepping;
    }

    @WrapMethod(method = "physicsTick")
    private void dimparallel_factory$pipeline(double dt, Operation<Void> original) {
        boolean previous = dimparallel_factory$stepping;
        dimparallel_factory$stepping = true;
        try {
            original.call(dt);
        } catch (Throwable failure) {
            queuedWakeUps.clear();
            throw failure;
        } finally {
            dimparallel_factory$stepping = previous;
        }
    }

    @Redirect(method = "wakeUp", at = @At(value = "FIELD", opcode = Opcodes.GETSTATIC,
        target = "Ldev/ryanhcode/sable/sublevel/system/SubLevelPhysicsSystem;IN_PHYSICS_STEP:Z"))
    private boolean dimparallel_factory$inThisScene() {
        return dimparallel_factory$stepping;
    }

    // Native helpers can append concurrently. They join before the owner iterates this list.
    @WrapOperation(method = "wakeUp", at = @At(value = "INVOKE",
        target = "Lit/unimi/dsi/fastutil/objects/ReferenceList;add(Ljava/lang/Object;)Z"))
    private boolean dimparallel_factory$queueBody(ReferenceList<?> queue, Object body, Operation<Boolean> add) {
        synchronized (queue) {
            return add.call(queue, body);
        }
    }
}
