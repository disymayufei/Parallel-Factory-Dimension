package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.item.NozzleDecorationRing;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = {
    "dev.propulsionteam.propulsionsimulated.content.thruster.thruster.ThrusterBlockEntity",
    "dev.propulsionteam.propulsionsimulated.content.thruster.creative_thruster.CreativeThrusterBlockEntity"
}, remap = false)
public interface PropulsionControllerAccessor extends NozzleDecorationRing.Multiblock {
    @Override
    @Accessor("controllerPos")
    BlockPos dimparallel$controllerPosition();
}
