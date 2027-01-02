package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import java.util.Random;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.shadowsoffire.apothic_attributes.impl.AttributeEvents", remap = false)
abstract class ApothicDodgeMixin {
    // setSeed and nextFloat must use the same invocation's seed.
    @ModifyExpressionValue(method = "isDodging", require = 0, at = @At(value = "FIELD",
        target = "Ldev/shadowsoffire/apothic_attributes/impl/AttributeEvents;dodgeRand:Ljava/util/Random;"))
    private static Random dimparallel_factory$roll(Random original, @Share("roll") LocalRef<Random> roll) {
        if (!DimensionTickCoordinator.isParallelThread()) {
            return original;
        }
        if (roll.get() == null) {
            roll.set(new Random(0));
        }
        return roll.get();
    }
}
