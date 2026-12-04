package cn.disy920.dimparallel_factory.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** 选中可选的 Rapier 类，由 DimParallelMixinPlugin 修改原生方法的访问标志。 */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.physics.impl.rapier.Rapier3D", remap = false)
public abstract class SableRapierStepMixin {
}
