package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.SableStepChanges;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** CBC still decides immediately whether to remove the contact. Only the owner writes the result. */
@Pseudo
@Mixin(targets = "rbasamoyai.createbigcannons.compat.sable.ShellSubLevelImpactCallback", remap = false)
abstract class SableShellCollisionMixin {
    private static final String SHELL = "Lrbasamoyai/createbigcannons/munitions/big_cannon/FuzedBlockEntity;";

    @WrapOperation(method = "sable$onCollision", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState dimparallel_factory$state(ServerLevel level, BlockPos pos, Operation<BlockState> original) {
        if (!SableStepChanges.isStepping(level)) {
            return original.call(level, pos);
        }
        var chunk = SableStepChanges.loadedChunk(level, pos);
        return chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(pos);
    }

    @WrapOperation(method = "sable$onCollision", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"))
    private BlockEntity dimparallel_factory$shell(ServerLevel level, BlockPos pos, Operation<BlockEntity> original,
            @Share("shell") LocalRef<BlockEntity> hit) {
        if (!SableStepChanges.isStepping(level)) {
            return original.call(level, pos);
        }
        var shell = SableStepChanges.loadedEntity(level, pos);
        hit.set(shell);
        return shell;
    }

    @WrapOperation(method = "sable$onCollision", at = @At(value = "INVOKE",
        target = SHELL + "getFuze()Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack dimparallel_factory$readFuze(@Coerce Object shell, Operation<ItemStack> original) {
        var pending = SableStepChanges.pendingFuze((BlockEntity)shell);
        return pending == null ? original.call(shell) : pending.copy();
    }

    @WrapOperation(method = "sable$onCollision", at = @At(value = "INVOKE",
        target = SHELL + "setFuze(Lnet/minecraft/world/item/ItemStack;)V"))
    private void dimparallel_factory$writeFuze(@Coerce Object shell, ItemStack stack, Operation<Void> original) {
        var snapshot = stack.copy();
        if (!SableStepChanges.deferFuze((BlockEntity)shell, snapshot, () -> original.call(shell, snapshot))) {
            original.call(shell, stack);
        }
    }

    @WrapOperation(method = "sable$onCollision", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/MinecraftServer;tell(Ljava/lang/Runnable;)V"))
    private void dimparallel_factory$detonate(MinecraftServer server, Runnable task, Operation<Void> original,
            @Share("shell") LocalRef<BlockEntity> hit) {
        var shell = hit.get();
        if (shell == null) {
            original.call(server, task);
            return;
        }
        // The original TickTask checks only the block type. A replacement at the same coordinates
        // must not receive this impact, even when two contacts both request detonation.
        if (shell.getLevel() instanceof ServerLevel level) {
            SableStepChanges.enqueueWorldEffect(level, () -> {
                if (SableStepChanges.loadedEntity(level, shell.getBlockPos()) == shell) {
                    task.run();
                }
            });
        }
    }
}
