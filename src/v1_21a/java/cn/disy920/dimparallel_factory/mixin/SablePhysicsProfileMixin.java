package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.BlockEntityProfile;
import cn.disy920.dimparallel_factory.factory.performance.DimensionTimings.Kind;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** 计入完整的物理子步及前后处理，保持 Rapier 原生方法和已有锁顺序不变。 */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem", remap = false)
abstract class SablePhysicsProfileMixin {
    @WrapMethod(method = "tickPipelinePhysics", require = 0)
    private void dimparallel_factory$profilePhysics(ServerSubLevelContainer container, Operation<Void> original) {
        var timings = BlockEntityProfile.currentTimings();
        if (timings != null) {
            timings.enter(Kind.PHYSICS);
        }
        try {
            original.call(container);
        } finally {
            if (timings != null) {
                timings.exit();
            }
        }
    }
}
