package cn.disy920.dimparallel_factory.mixin;

import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(CompoundContainer.class)
public interface CreateOrderDoubleChestAccessor {
    @Accessor("container1") Container dimparallel_factory$first();
    @Accessor("container2") Container dimparallel_factory$second();
}
