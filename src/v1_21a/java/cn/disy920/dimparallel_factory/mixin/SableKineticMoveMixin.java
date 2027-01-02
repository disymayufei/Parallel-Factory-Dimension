package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Sable 搬运时只更新方块自身坐标。Create 的动力来源另存为绝对坐标。 */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.SubLevelAssemblyHelper", remap = false)
abstract class SableKineticMoveMixin {
    @WrapOperation(method = "moveBlocks", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/entity/BlockEntity;loadWithComponents(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)V"))
    private static void dimparallel_factory$moveKineticSource(BlockEntity entity, CompoundTag data,
            HolderLookup.Provider access, Operation<Void> original, ServerLevel from, AssemblyTransform transform,
            Iterable<BlockPos> blocks, @Share("dimparallel_factory$moved") LocalRef<LongOpenHashSet> moved) {
        if (entity instanceof KineticBlockEntity && DimensionTickCoordinator.serverFeaturesEnabled()) {
            dimparallel_factory$moveSource(data, transform, blocks, moved);
            if (data.contains("TorsionSpringOutput", Tag.TAG_COMPOUND)) {
                dimparallel_factory$moveSource(data.getCompound("TorsionSpringOutput"), transform, blocks, moved);
            }
        }
        original.call(entity, data, access);
    }

    @Unique
    private static void dimparallel_factory$moveSource(CompoundTag data, AssemblyTransform transform,
            Iterable<BlockPos> blocks, LocalRef<LongOpenHashSet> moved) {
        if (!data.contains("Source", Tag.TAG_INT_ARRAY)) {
            return;
        }
        int[] xyz = data.getIntArray("Source");
        if (xyz.length != 3) {
            return;
        }
        // 仅在此次搬运中建立一次索引。外部动力源不能被映射到船内同一相对位置。
        if (moved.get() == null) {
            LongOpenHashSet positions = new LongOpenHashSet();
            for (BlockPos pos : blocks) {
                positions.add(pos.asLong());
            }
            moved.set(positions);
        }
        BlockPos source = new BlockPos(xyz[0], xyz[1], xyz[2]);
        if (moved.get().contains(source.asLong())) {
            BlockPos target = transform.apply(source);
            data.putIntArray("Source", new int[]{target.getX(), target.getY(), target.getZ()});
        }
    }
}
