package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.TurtleEggBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 破坏方块和踩碎龟蛋分别检查权限。 */
@Mixin(TurtleEggBlock.class)
public abstract class TurtleEggFactoryProtectionMixin {
    @Inject(method = "destroyEgg", at = @At("HEAD"), cancellable = true)
    private void dimparallel_factory$protectEgg(Level level, BlockState state, BlockPos pos, Entity entity,
                                       int inverseChance, CallbackInfo ci) {
        if (entity instanceof ServerPlayer player && !FactoryProtection.canPlayerPerform(player, "break_turtle_egg")) {
            ci.cancel();
        }
    }
}
