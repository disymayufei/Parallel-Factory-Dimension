package cn.disy920.dimparallel_factory.factory.permission;

import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import com.simibubi.create.AllTags;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import com.simibubi.create.content.equipment.wrench.WrenchItem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Loaded only with Create. A wrench may award loot before the block is removed. */
public final class CreateWrenchProtection {
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onWrench(PlayerInteractEvent.RightClickBlock event) {
        if (isWrench(event.getItemStack())
                && denied(event.getLevel(), event.getEntity(), event.getPos())) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }

    public static boolean isWrench(ItemStack stack) {
        return stack.getItem() instanceof WrenchItem || stack.is(Tags.Items.TOOLS_WRENCH);
    }

    public static boolean denied(Level world, Player actor, BlockPos pos) {
        if (!(world instanceof ServerLevel level) || !(actor instanceof ServerPlayer player)
                || !player.isShiftKeyDown() || player.isSpectator()
                || !(level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)) {
            return false;
        }
        // Both useOn branches can dismantle. The pickup tag path does not fire BreakEvent.
        var state = level.getBlockState(pos);
        return (state.getBlock() instanceof IWrenchable || AllTags.AllBlockTags.WRENCH_PICKUP.matches(state))
            && !FactoryProtection.canPlayerPerformAt(level, player, "break_block");
    }
}
