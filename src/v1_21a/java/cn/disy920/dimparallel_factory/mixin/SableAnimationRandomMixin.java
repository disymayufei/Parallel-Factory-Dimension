package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.SynchronizedRandomSource;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ClientLevel.class)
abstract class SableAnimationRandomMixin {
    // Sable 在 animateTick 的末尾捕获该局部变量，方块动画回调也可能保留它。
    @ModifyExpressionValue(method = "animateTick(III)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/util/RandomSource;create()Lnet/minecraft/util/RandomSource;"), require = 1)
    RandomSource dimparallel_factory$protectAnimationRandom(RandomSource source) {
        return new SynchronizedRandomSource(source, source);
    }
}
