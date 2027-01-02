package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.player.ItemFishedEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.crabmod.hotbath.events.FishingPreventionHandler", remap = false)
abstract class HotbathFishingMixin {
    private static final String LAST = "Lcom/crabmod/hotbath/events/FishingPreventionHandler;lastFishingRodPosition:Lnet/minecraft/core/BlockPos;";
    @Unique private static final Map<Player, GlobalPos> dimparallel_factory$casts = Collections.synchronizedMap(new WeakHashMap<>());

    @WrapOperation(method = "onPlayerRightClickItem", require = 1, at = @At(value = "FIELD", target = LAST, opcode = Opcodes.PUTSTATIC))
    private static void dimparallel_factory$cast(BlockPos pos, Operation<Void> original, PlayerInteractEvent.RightClickItem event) {
        if (DimensionTickCoordinator.isEnabled()) {
            dimparallel_factory$casts.put(event.getEntity(), GlobalPos.of(event.getLevel().dimension(), pos));
        } else {
            original.call(pos);
        }
    }

    @WrapOperation(method = "onItemFished", require = 2, at = @At(value = "FIELD", target = LAST, opcode = Opcodes.GETSTATIC))
    private static BlockPos dimparallel_factory$position(Operation<BlockPos> original, ItemFishedEvent event) {
        if (!DimensionTickCoordinator.isEnabled()) {
            return original.call();
        }
        var player = event.getEntity();
        var cast = dimparallel_factory$casts.get(player);
        return cast != null && cast.dimension().equals(player.level().dimension()) ? cast.pos() : null;
    }
}
