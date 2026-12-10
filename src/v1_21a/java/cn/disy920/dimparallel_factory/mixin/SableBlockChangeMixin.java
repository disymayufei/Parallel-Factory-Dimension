package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.SableStepChanges;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.SableCommonEvents", remap = false)
abstract class SableBlockChangeMixin {
    @WrapMethod(method = "handleBlockChange")
    private static void dimparallel_factory$afterStep(ServerLevel level, LevelChunk chunk, int x, int y, int z,
            BlockState before, BlockState after, Operation<Void> original) {
        if (SableStepChanges.isStepping(level) && SableStepChanges.enqueue(level,
                () -> original.call(level, chunk, x, y, z, before, after))) {
            return;
        }
        original.call(level, chunk, x, y, z, before, after);
    }
}
