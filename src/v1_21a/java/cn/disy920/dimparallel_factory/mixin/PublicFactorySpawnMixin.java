package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.command.SableSpawnCommands", remap = false)
public abstract class PublicFactorySpawnMixin {
    @Inject(method = {
        "spawnJenga", "cloneSubLevel", "spawnSphere",
        "executeSpawnSchematicCommand", "executeSpawnRopeTestCommand", "executeSpawnJointTestCommand",
        "spawnSlopeTest", "spawnGrid", "spawnBlock",
        "spawnPlatform" },
        at = @At("HEAD"), cancellable = true)
    private static void dimparallel_factory$preventSpawn(CallbackInfoReturnable<Integer> result,
            @Local(argsOnly = true) CommandContext<CommandSourceStack> context) {
        var source = context.getSource();
        if (PublicFactory.blocksPhysics(source.getLevel())) {
            source.sendFailure(Component.literal(PublicFactory.physicsMessage(source.getLevel())));
            result.setReturnValue(0);
        }
    }
}
