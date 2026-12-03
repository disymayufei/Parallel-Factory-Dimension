package cn.disy920.dimparallel_factory.mixin;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Explosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Explosion.class)
public interface ExplosionDamageSourceAccessor {
    @Accessor("damageSource")
    DamageSource dimparallel_factory$getDamageSource();
}
