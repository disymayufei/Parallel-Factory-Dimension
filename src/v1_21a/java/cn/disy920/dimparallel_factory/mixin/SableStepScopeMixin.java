package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.SableStepChanges;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.object.ArbitraryPhysicsObject;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import java.util.Collection;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** A block edit in another dimension can overlap the globally serialized Sable tick. */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem", remap = false)
abstract class SableStepScopeMixin {
    @Shadow public static boolean IN_PHYSICS_STEP;
    @Shadow public static SubLevelPhysicsSystem currentlySteppingSystem;
    @Shadow @Final private Collection<ArbitraryPhysicsObject> arbitraryObjects;
    @Shadow @Final private Collection<ArbitraryPhysicsObject> queuedWakeUps;
    @Shadow @Final private PhysicsPipeline pipeline;

    // Preserve Sable's public callback context, including a possible outer tick. The original
    // clears both fields only on normal return. Do not leave failed work queued for a later tick.
    @WrapMethod(method = "tick")
    private void dimparallel_factory$restoreContext(SubLevelContainer container, Operation<Void> original) {
        var previous = currentlySteppingSystem;
        boolean active = IN_PHYSICS_STEP;
        try {
            original.call(container);
        } catch (Throwable failure) {
            queuedWakeUps.clear();
            throw failure;
        } finally {
            IN_PHYSICS_STEP = active;
            currentlySteppingSystem = previous;
        }
    }

    @Redirect(method = {"handleBlockChange", "wakeUpObjectsAt"}, require = 2,
        at = @At(value = "FIELD", opcode = Opcodes.GETSTATIC,
            target = "Ldev/ryanhcode/sable/sublevel/system/SubLevelPhysicsSystem;IN_PHYSICS_STEP:Z"))
    private boolean dimparallel_factory$inThisWorld() {
        return pipeline instanceof SableStepChanges.Pipeline scope ? scope.dimparallel_factory$inPhysicsTick()
            : IN_PHYSICS_STEP && currentlySteppingSystem == (Object)this;
    }

    // Keep Sable's reference-identity set and deduplication. Never hold its lock while calling wakeUp.
    @WrapOperation(method = "wakeUpObjectsAt", at = @At(value = "INVOKE",
        target = "Ljava/util/Collection;add(Ljava/lang/Object;)Z"))
    private boolean dimparallel_factory$queueObject(Collection<?> queue, Object body, Operation<Boolean> add) {
        synchronized (queue) {
            return add.call(queue, body);
        }
    }

    // A box removed after the contact has already released its native handle.
    @WrapOperation(method = "tickPipelinePhysics", at = @At(value = "INVOKE",
        target = "Ldev/ryanhcode/sable/api/physics/object/ArbitraryPhysicsObject;wakeUp()V"))
    private void dimparallel_factory$wakeLiveBody(ArbitraryPhysicsObject body, Operation<Void> original) {
        if (arbitraryObjects.contains(body)) {
            original.call(body);
        }
    }
}
