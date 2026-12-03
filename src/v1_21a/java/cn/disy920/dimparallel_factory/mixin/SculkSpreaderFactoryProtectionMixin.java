package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.SculkSpreader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 禁止蔓延时保留已有的蔓延游标，以便重新开启后继续。 */
@Mixin(SculkSpreader.class)
public abstract class SculkSpreaderFactoryProtectionMixin {
    @Inject(method = "updateCursors", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$protectSculk(LevelAccessor level, BlockPos pos, RandomSource random,
                                           boolean spread, CallbackInfo ci) {
        if (level instanceof ServerLevel serverLevel
                && !FactoryProtection.permitsEnvironment(serverLevel, "sculk_spread")) {
            ci.cancel();
        }
    }
}
