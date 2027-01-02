package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.simibubi.create.content.schematics.SchematicPrinter;
import net.minecraft.network.chat.Component;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.schematics.packet.SchematicPlacePacket", remap = false)
public abstract class PublicFactorySchematicMixin {
    @Inject(method = "handle", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lcom/simibubi/create/content/schematics/SchematicPrinter;loadSchematic(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Z)V"),
        cancellable = true)
    private void dimparallel_factory$checkSchematic(ServerPlayer player, CallbackInfo ci, @Local SchematicPrinter printer) {
        if (!PublicFactory.blocksPhysics(player.level())) {
            return;
        }
        // Sable adds these methods to Create at runtime. Ordinary schematics remain usable.
        try {
            Object level = printer.getClass().getMethod("sable$getSchematicLevel").invoke(printer);
            if (level == null || ((java.util.List<?>) level.getClass().getMethod("sable$getSubLevels").invoke(level)).isEmpty()) {
                return;
            }
        } catch (NoSuchMethodException absent) {
            return;
        } catch (ReflectiveOperationException error) {
            com.mojang.logging.LogUtils.getLogger().warn("Unable to inspect public factory schematic", error);
        }
        player.sendSystemMessage(Component.literal(PublicFactory.physicsMessage(player.level())));
        ci.cancel();
    }
}
