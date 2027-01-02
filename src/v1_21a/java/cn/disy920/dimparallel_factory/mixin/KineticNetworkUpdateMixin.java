package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Additional Logistics 1.4.5. Keep the upstream walk, ordering and connection callbacks. */
@Pseudo
@Mixin(targets = "dev.khloeleclair.create.additionallogistics.common.content.kinetics.lazy.base.AbstractLowEntityKineticBlockEntity",
    remap = false)
abstract class KineticNetworkUpdateMixin {
    @Unique private static final Direction[] dimparallel_factory$alongX = {Direction.WEST, Direction.EAST};
    @Unique private static final Direction[] dimparallel_factory$alongY = {Direction.DOWN, Direction.UP};
    @Unique private static final Direction[] dimparallel_factory$alongZ = {Direction.NORTH, Direction.SOUTH};

    // The first read supplies the queue copy. The second clears it. Give both
    // reads the same detached batch, never clear arrivals from a later worker.
    @WrapOperation(method = "updateDirty", require = 2, allow = 2, at = @At(value = "FIELD",
        opcode = Opcodes.GETSTATIC,
        target = "Ldev/khloeleclair/create/additionallogistics/common/content/kinetics/lazy/base/AbstractLowEntityKineticBlockEntity;dirtyPositions:Ljava/util/Set;"))
    private static Set<?> dimparallel_factory$takeBatch(Operation<Set<?>> original,
            @Share("kineticBatch") LocalRef<Set<?>> batch) {
        var copy = batch.get();
        if (copy == null) {
            // SharedTablePatches wraps this field in Collections.synchronizedSet.
            var incoming = original.call();
            synchronized (incoming) {
                copy = new LinkedHashSet<>(incoming);
                incoming.clear();
            }
            batch.set(copy);
        }
        return copy;
    }

    @ModifyExpressionValue(method = "updateDirty", require = 1, at = @At(value = "FIELD", ordinal = 0,
        target = "Ldev/khloeleclair/create/additionallogistics/common/content/kinetics/lazy/base/AbstractLowEntityKineticBlockEntity$LevelBlockPos;level:Lnet/minecraft/world/level/Level;"))
    private static Level dimparallel_factory$beforeWalk(Level level, @Share("kineticWorld") LocalRef<Level> world) {
        world.set(level);
        if (level instanceof ServerLevel serverLevel) {
            IndependentFactories.acquire(serverLevel);
        }
        return level;
    }

    @WrapOperation(method = "updateDirty", require = 1, at = @At(value = "INVOKE",
        target = "Ljava/util/LinkedList;removeIf(Ljava/util/function/Predicate;)Z"))
    private static boolean dimparallel_factory$excludeVisited(LinkedList<?> queue, Predicate<Object> visited,
            Operation<Boolean> original, @Share("kineticWorld") LocalRef<Level> world) {
        Level level = world.get();
        Predicate<Object> sameWorld = candidate -> candidate instanceof KineticPendingLevelAccessor key
            && key.dimparallel_factory$pendingLevel() == level && visited.test(candidate);
        return original.call(queue, sameWorld);
    }

    // These stock types inherit the unconditional axis check from
    // AbstractLazySimpleKineticBlock. Flexible shafts and subclasses can turn.
    // The original loop only reads the array, in Direction.values() order.
    @Redirect(method = "addToDirtyList", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/core/Direction;values()[Lnet/minecraft/core/Direction;"))
    private static Direction[] dimparallel_factory$possibleFaces(@Local(argsOnly = true) BlockState state) {
        return switch (state.getBlock().getClass().getName()) {
            case "dev.khloeleclair.create.additionallogistics.common.content.kinetics.lazy.shaft.LazyShaftBlock",
                 "dev.khloeleclair.create.additionallogistics.common.content.kinetics.lazy.shaft.EncasedLazyShaftBlock",
                 "dev.khloeleclair.create.additionallogistics.common.content.kinetics.lazy.cog.LazyCogWheelBlock",
                 "dev.khloeleclair.create.additionallogistics.common.content.kinetics.lazy.cog.EncasedLazyCogWheelBlock"
                -> {
                    var axis = state.getValue(BlockStateProperties.AXIS);
                    yield axis == Direction.Axis.X ? dimparallel_factory$alongX
                        : axis == Direction.Axis.Y ? dimparallel_factory$alongY : dimparallel_factory$alongZ;
                }
            default -> Direction.values();
        };
    }
}
