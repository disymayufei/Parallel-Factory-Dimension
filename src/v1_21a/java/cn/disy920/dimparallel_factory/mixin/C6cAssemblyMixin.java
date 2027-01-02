package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.AssemblyScope;
import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.SubLevelAssemblyHelper", remap = false)
abstract class C6cAssemblyMixin {
    @WrapMethod(method = "moveBlocks", require = 1)
    private static void dimparallel_factory$scope(ServerLevel source, AssemblyTransform transform,
            Iterable<BlockPos> blocks, Operation<Void> original) {
        if (DimensionTickCoordinator.isEnabled()) {
            AssemblyScope.move(source, transform.getLevel(), () -> original.call(source, transform, blocks));
        } else {
            original.call(source, transform, blocks);
        }
    }
}
