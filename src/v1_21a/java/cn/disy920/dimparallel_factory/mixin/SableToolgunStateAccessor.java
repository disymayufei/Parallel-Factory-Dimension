package cn.disy920.dimparallel_factory.mixin;

import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "com.enxv.aeronauticsstructuretool.server.SubLevelCollisionToggleManager$ActiveCollisionState", remap = false)
public interface SableToolgunStateAccessor {
    @Accessor("level")
    ServerLevel dimparallel_factory$collisionLevel();
}
