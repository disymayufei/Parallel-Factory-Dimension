package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.function.Function;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.neoforged.neoforge.common.world.chunk.ForcedChunkManager;

@Mixin(value = ForcedChunkManager.class, remap = false)
public abstract class PublicFactoryTicketsMixin {
    // Reject persistent tickets before NeoForge records their owner. Releases must still work.
    @Inject(method = "forceChunk(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/resources/ResourceLocation;"
        + "Ljava/lang/Comparable;IIZZLnet/minecraft/server/level/TicketType;Ljava/util/function/Function;)Z",
        at = @At("HEAD"), cancellable = true)
    private static void dimparallel_factory$denyTicket(ServerLevel level, ResourceLocation controller, Comparable<?> owner,
            int x, int z, boolean add, boolean ticking, TicketType<?> type, Function<?, ?> getter,
            CallbackInfoReturnable<Boolean> result) {
        if (add && PublicFactory.isPublic(level)) {
            result.setReturnValue(false);
        }
    }
}
