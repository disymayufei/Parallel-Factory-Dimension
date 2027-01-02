package cn.disy920.dimparallel_factory.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.sublevel.SubLevel", remap = false)
public interface SableBoundsAccessor {
    @Invoker("tick")
    void dimparallel_factory$tickPlot();

    @Invoker("isRemoved")
    boolean dimparallel_factory$removed();

    @Invoker("updateBoundingBox")
    void dimparallel_factory$updateBounds();

    @Invoker("forceUpdateGlobalBounds")
    void dimparallel_factory$copyBounds();
}
