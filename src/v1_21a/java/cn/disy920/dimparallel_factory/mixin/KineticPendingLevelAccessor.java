package cn.disy920.dimparallel_factory.mixin;

import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "dev.khloeleclair.create.additionallogistics.common.content.kinetics.lazy.base.AbstractLowEntityKineticBlockEntity$LevelBlockPos",
    remap = false)
public interface KineticPendingLevelAccessor {
    @Accessor("level")
    Level dimparallel_factory$pendingLevel();
}
