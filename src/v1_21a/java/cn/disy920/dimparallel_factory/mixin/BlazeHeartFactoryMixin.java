package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.bmt.kaleidoscope_nether.entity.BlazeHeartProjectile", remap = false)
public abstract class BlazeHeartFactoryMixin {
    // 烈焰珍珠默认用投掷者作为爆炸来源，因此仅凭爆炸来源无法识别珍珠本身。
    @WrapOperation(method = "onHit", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;explode(Lnet/minecraft/world/entity/Entity;DDDFZLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;"))
    private Explosion dimparallel_factory$markPearlBlast(Level level, Entity source, double x, double y, double z,
            float radius, boolean fire, Level.ExplosionInteraction interaction, Operation<Explosion> original) {
        if (!FactoryProtection.allowBlazeHeartDropDamage((Projectile) (Object) this)) {
            return original.call(level, source, x, y, z, radius, fire, interaction);
        }
        var damage = new FactoryProtection.BlazeHeartDropDamage(Explosion.getDefaultDamageSource(level, source));
        return level.explode(source, damage, null, x, y, z, radius, fire, interaction);
    }
}
