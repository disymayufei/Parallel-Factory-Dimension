package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** NeoForge uses one static capture for all levels. Keep its begin/stop and event ordering. */
@Mixin(Block.class)
abstract class BlockDropCaptureMixin {
    @Unique private static final ThreadLocal<List<ItemEntity>> dimparallel_factory$drops = new ThreadLocal<>();

    @Redirect(method = {"beginCapturingDrops", "stopCapturingDrops"}, require = 2, remap = false,
        at = @At(value = "FIELD", opcode = Opcodes.PUTSTATIC,
            target = "Lnet/minecraft/world/level/block/Block;capturedDrops:Ljava/util/List;"))
    private static void dimparallel_factory$setCapture(List<ItemEntity> drops) {
        if (drops == null) {
            dimparallel_factory$drops.remove();
        } else {
            dimparallel_factory$drops.set(drops);
        }
    }

    @Redirect(method = {"stopCapturingDrops", "popResource(Lnet/minecraft/world/level/Level;Ljava/util/function/Supplier;Lnet/minecraft/world/item/ItemStack;)V"},
        require = 3, remap = false, at = @At(value = "FIELD", opcode = Opcodes.GETSTATIC,
            target = "Lnet/minecraft/world/level/block/Block;capturedDrops:Ljava/util/List;"))
    private static List<ItemEntity> dimparallel_factory$getCapture() {
        return dimparallel_factory$drops.get();
    }

    // A loot callback may break another block or throw before stopCapturingDrops.
    // Restore the outer list only after the inner BlockDropsEvent has finished.
    @Unique
    private static void dimparallel_factory$scope(Operation<Void> original, Object... args) {
        var outer = dimparallel_factory$drops.get();
        try {
            original.call(args);
        } finally {
            if (outer == null) {
                dimparallel_factory$drops.remove();
            } else {
                dimparallel_factory$drops.set(outer);
            }
        }
    }

    @WrapMethod(method = "dropResources(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V", require = 1)
    private static void dimparallel_factory$simple(BlockState state, Level level, BlockPos pos, Operation<Void> original) {
        dimparallel_factory$scope(original, state, level, pos);
    }

    @WrapMethod(method = "dropResources(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/BlockEntity;)V", require = 1)
    private static void dimparallel_factory$withEntity(BlockState state, LevelAccessor level, BlockPos pos,
            BlockEntity entity, Operation<Void> original) {
        dimparallel_factory$scope(original, state, level, pos, entity);
    }

    @WrapMethod(method = "dropResources(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/item/ItemStack;)V", require = 1)
    private static void dimparallel_factory$withTool(BlockState state, Level level, BlockPos pos, BlockEntity entity,
            Entity breaker, ItemStack tool, Operation<Void> original) {
        dimparallel_factory$scope(original, state, level, pos, entity, breaker, tool);
    }
}
