package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PathNavigationRegion.class)
abstract class PathNavigationRegionMixin {
    @Shadow @Final protected int centerX;
    @Shadow @Final protected int centerZ;
    @Shadow @Final protected ChunkAccess[][] chunks;
    @Shadow @Final protected Level level;

    @Unique private static final String dimparallel_factory$chunkAt =
        "Lnet/minecraft/world/level/PathNavigationRegion;getChunk(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/chunk/ChunkAccess;";

    @Unique private EmptyLevelChunk[][] dimparallel_factory$missing;
    @Unique private Long2ObjectLinkedOpenHashMap<EmptyLevelChunk> dimparallel_factory$outside;
    @Unique private static final int dimparallel_factory$outsideLimit = 16;

    // Inject at the lookup so vanilla's out-of-height AIR and EMPTY returns run first.
    @Inject(method = "getBlockState", at = @At(value = "INVOKE", target = dimparallel_factory$chunkAt), cancellable = true, require = 0)
    private void dimparallel_factory$readMissingBlock(BlockPos pos, CallbackInfoReturnable<BlockState> result) {
        if (dimparallel_factory$missingAt(pos)) {
            result.setReturnValue(Blocks.VOID_AIR.defaultBlockState());
        }
    }

    @Inject(method = "getFluidState", at = @At(value = "INVOKE", target = dimparallel_factory$chunkAt), cancellable = true, require = 0)
    private void dimparallel_factory$readMissingFluid(BlockPos pos, CallbackInfoReturnable<FluidState> result) {
        if (dimparallel_factory$missingAt(pos)) {
            result.setReturnValue(Fluids.EMPTY.defaultFluidState());
        }
    }

    @Inject(method = "getBlockEntity", at = @At(value = "INVOKE", target = dimparallel_factory$chunkAt), cancellable = true, require = 0)
    private void dimparallel_factory$readMissingBlockEntity(BlockPos pos, CallbackInfoReturnable<BlockEntity> result) {
        if (dimparallel_factory$missingAt(pos)) {
            result.setReturnValue(null);
        }
    }

    @Unique
    private boolean dimparallel_factory$missingAt(BlockPos pos) {
        if (!(level instanceof ServerLevel) || !DimensionTickCoordinator.serverFeaturesEnabled()) {
            return false;
        }
        int x = (pos.getX() >> 4) - centerX;
        int z = (pos.getZ() >> 4) - centerZ;
        return x < 0 || x >= chunks.length || z < 0 || z >= chunks[x].length || chunks[x][z] == null;
    }

    // Both vanilla fallbacks (a hole in the snapshot and a coordinate outside it).
    // Keep the original snapshot intact: a null slot still denotes an unavailable chunk.
    @WrapOperation(method = "getChunk(II)Lnet/minecraft/world/level/chunk/ChunkAccess;",
        at = @At(value = "NEW", target = "net/minecraft/world/level/chunk/EmptyLevelChunk"), require = 0, expect = 2)
    private EmptyLevelChunk dimparallel_factory$borrowEmpty(Level level, ChunkPos pos, Holder<Biome> biome,
                                                            Operation<EmptyLevelChunk> original) {
        if (!(level instanceof ServerLevel) || !DimensionTickCoordinator.serverFeaturesEnabled()) {
            return original.call(level, pos, biome);
        }
        synchronized (this) {
            int x = pos.x - centerX;
            int z = pos.z - centerZ;
            if (x >= 0 && x < chunks.length && z >= 0 && z < chunks[x].length) {
                if (dimparallel_factory$missing == null) {
                    dimparallel_factory$missing = new EmptyLevelChunk[chunks.length][];
                }
                var row = dimparallel_factory$missing[x];
                if (row == null) {
                    row = new EmptyLevelChunk[chunks[x].length];
                    dimparallel_factory$missing[x] = row;
                }
                if (row[z] == null) {
                    row[z] = original.call(level, pos, biome);
                }
                return row[z];
            }
            if (dimparallel_factory$outside == null) {
                dimparallel_factory$outside = new Long2ObjectLinkedOpenHashMap<>(dimparallel_factory$outsideLimit);
            }
            long key = pos.toLong();
            var cached = dimparallel_factory$outside.getAndMoveToFirst(key);
            if (cached == null) {
                cached = original.call(level, pos, biome);
                if (dimparallel_factory$outside.size() == dimparallel_factory$outsideLimit) {
                    dimparallel_factory$outside.removeLast();
                }
                dimparallel_factory$outside.putAndMoveToFirst(key, cached);
            }
            return cached;
        }
    }
}
