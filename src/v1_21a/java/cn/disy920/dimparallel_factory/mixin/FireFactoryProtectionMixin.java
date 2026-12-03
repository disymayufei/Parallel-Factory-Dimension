package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 禁止新起火和烧毁方块，已有火焰仍可自然衰减并熄灭。 */
@Mixin(FireBlock.class)
public abstract class FireFactoryProtectionMixin {
    @Inject(method = "checkBurnOut", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$protectBurning(Level level, BlockPos pos, int chance, RandomSource random,
                                             int age, Direction face, CallbackInfo ci) {
        if (!FactoryProtection.permitsEnvironment(level, "fire_spreading")) {
            ci.cancel();
        }
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z",
        ordinal = 1))
    private boolean dimparallel_factory$protectSpread(ServerLevel level, BlockPos pos, BlockState state, int flags,
                                              Operation<Boolean> original) {
        return FactoryProtection.permitsEnvironment(level, "fire_spreading") && original.call(level, pos, state, flags);
    }
}
