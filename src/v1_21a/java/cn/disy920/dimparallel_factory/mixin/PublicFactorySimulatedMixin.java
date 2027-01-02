package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.simibubi.create.content.contraptions.AssemblyException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.util.SimAssemblyHelper", remap = false)
public abstract class PublicFactorySimulatedMixin {
    @Inject(method = "assembleFromSingleBlock", at = @At("HEAD"), cancellable = true)
    private static void dimparallel_factory$denyAssembly(Level level, BlockPos pos, BlockPos origin,
            boolean a, boolean b, CallbackInfoReturnable<Object> result) throws AssemblyException {
        if (PublicFactory.blocksPhysics(level)) {
            throw new AssemblyException(Component.literal(PublicFactory.physicsMessage(level)));
        }
    }
}
