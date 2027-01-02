package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.LevelBatches;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.swigbox.sablecleanup.SubLevelContainerListener", remap = false)
abstract class SableCreatorMixin {
    @WrapOperation(method = "onPlayerRightClick", require = 1, at = @At(value = "FIELD", opcode = Opcodes.PUTSTATIC,
        target = "Lcom/swigbox/sablecleanup/lifetime/SubLevelCreatorData;pendingCreatorName:Ljava/lang/String;"))
    private void dimparallel_factory$remember(String name, Operation<Void> original, PlayerInteractEvent.RightClickBlock event) {
        if (DimensionTickCoordinator.isEnabled() && event.getLevel() instanceof LevelBatches.Owner owner) {
            owner.dimparallel_factory$batches().pendingCreator.set(name);
        } else {
            original.call(name);
        }
    }
}

@Pseudo
@Mixin(targets = "com.swigbox.sablecleanup.SubLevelContainerListener$1", remap = false)
abstract class SableCreatorConsumeMixin {
    private static final String PENDING = "Lcom/swigbox/sablecleanup/lifetime/SubLevelCreatorData;pendingCreatorName:Ljava/lang/String;";

    @WrapOperation(method = "onSubLevelAdded", require = 1, at = @At(value = "FIELD", opcode = Opcodes.GETSTATIC, target = PENDING))
    private String dimparallel_factory$take(Operation<String> original, SubLevel subLevel) {
        if (DimensionTickCoordinator.isEnabled() && subLevel.getLevel() instanceof LevelBatches.Owner owner) {
            return owner.dimparallel_factory$batches().pendingCreator.getAndSet(null);
        }
        return original.call();
    }

    @WrapOperation(method = "onSubLevelAdded", require = 1, at = @At(value = "FIELD", opcode = Opcodes.PUTSTATIC, target = PENDING))
    private void dimparallel_factory$clear(String value, Operation<Void> original, SubLevel subLevel) {
        // take() consumed the name atomically. Never erase a concurrent new click.
        if (!DimensionTickCoordinator.isEnabled() || !(subLevel.getLevel() instanceof LevelBatches.Owner)) {
            original.call(value);
        }
    }
}
