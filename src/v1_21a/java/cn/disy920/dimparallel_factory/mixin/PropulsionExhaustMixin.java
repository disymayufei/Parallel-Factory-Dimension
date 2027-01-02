package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.item.NozzleDecorationRing;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = {
    "dev.propulsionteam.propulsionsimulated.content.thruster.AbstractThrusterBlockEntity",
    "dev.propulsionteam.propulsionsimulated.content.thruster.thruster.ThrusterBlockEntity",
    "dev.propulsionteam.propulsionsimulated.content.thruster.creative_thruster.CreativeThrusterBlockEntity"
}, remap = false)
abstract class PropulsionExhaustMixin {
    @ModifyExpressionValue(method = "emitParticles", at = @At(value = "INVOKE",
        target = "createParticleOptions()Lnet/minecraft/core/particles/ParticleOptions;"), require = 1)
    private ParticleOptions dimparallel$decorateExhaust(ParticleOptions original) {
        return ((NozzleDecorationRing.Nozzle) this).dimparallel$selectExhaust(original);
    }
}
