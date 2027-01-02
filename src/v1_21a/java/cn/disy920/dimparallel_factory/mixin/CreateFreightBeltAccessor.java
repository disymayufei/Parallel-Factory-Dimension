package cn.disy920.dimparallel_factory.mixin;

import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.belt.transport.BeltInventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = BeltInventory.class, remap = false)
public interface CreateFreightBeltAccessor {
    @Accessor("belt") BeltBlockEntity dimparallel_factory$controller();
}
