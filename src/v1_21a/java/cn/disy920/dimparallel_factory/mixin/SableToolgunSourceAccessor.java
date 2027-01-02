package cn.disy920.dimparallel_factory.mixin;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "com.enxv.aeronauticsstructuretool.compat.drivebywire.DriveByWireWorldSourceRefreshManager$SourceKey", remap = false)
public interface SableToolgunSourceAccessor {
    @Accessor("dimension")
    ResourceKey<Level> dimparallel_factory$sourceDimension();
}
