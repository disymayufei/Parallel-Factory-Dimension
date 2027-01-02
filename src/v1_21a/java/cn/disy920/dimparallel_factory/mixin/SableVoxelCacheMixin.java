package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import it.unimi.dsi.fastutil.objects.Reference2BooleanMap;
import it.unimi.dsi.fastutil.objects.Reference2BooleanOpenHashMap;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Sable 的实体碰撞和完整方块判定各有一个全局函数，方块更新在进入 Rapier 前便会查询它们。 */
@Pseudo
@Mixin(targets = {
    "dev.ryanhcode.sable.physics.chunk.VoxelNeighborhoodState$1",
    "dev.ryanhcode.sable.physics.chunk.VoxelNeighborhoodState$2"
}, remap = false)
abstract class SableVoxelCacheMixin {
    // 两个函数各自按线程复用独立的表，保留 Sable 的引用比较和碰撞形状计算，不持锁调用方块代码。
    @Unique
    private final ThreadLocal<Reference2BooleanMap<BlockState>> dimparallel_factory$voxelCache =
        ThreadLocal.withInitial(Reference2BooleanOpenHashMap::new);

    @ModifyExpressionValue(
        method = "apply(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/level/block/state/BlockState;)Ljava/lang/Boolean;",
        at = {
            @At(value = "FIELD", target = "Ldev/ryanhcode/sable/physics/chunk/VoxelNeighborhoodState$1;cache:Lit/unimi/dsi/fastutil/objects/Reference2BooleanMap;"),
            @At(value = "FIELD", target = "Ldev/ryanhcode/sable/physics/chunk/VoxelNeighborhoodState$2;cache:Lit/unimi/dsi/fastutil/objects/Reference2BooleanMap;")
        })
    private Reference2BooleanMap<BlockState> dimparallel_factory$threadCache(Reference2BooleanMap<BlockState> original) {
        return dimparallel_factory$voxelCache.get();
    }
}
