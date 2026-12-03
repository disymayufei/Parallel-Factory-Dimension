package cn.disy920.dimparallel_factory.mixin;

import java.util.UUID;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.jetbrains.annotations.Nullable;

@Mixin(Projectile.class)
public interface ProjectileOwnerAccessor {
    @Accessor("ownerUUID")
    @Nullable UUID dimparallel_factory$getOwnerUUID();
}
