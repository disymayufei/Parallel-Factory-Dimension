package cn.disy920.dimparallel_factory.factory.permission;

import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.level.BlockEvent;

/** Keep Create's inventory delivery inside the lifetime of the corresponding item use. */
public final class FactoryWrenchPickup {
    private static final ThreadLocal<FactoryWrenchPickup> ACTIVE = new ThreadLocal<>();
    private final UseOnContext context;
    private final BlockState initial;
    private Runnable delivery;

    private FactoryWrenchPickup(UseOnContext context) {
        this.context = context;
        initial = context.getLevel().getBlockState(context.getClickedPos());
    }

    public static InteractionResult use(UseOnContext context, Supplier<InteractionResult> action) {
        if (!cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()
                || !(context.getLevel() instanceof ServerLevel level) || context.getPlayer() == null
                || !context.getPlayer().isShiftKeyDown()
                || !(level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)) {
            return action.get();
        }
        var outer = ACTIVE.get();
        if (outer != null && outer.context == context) {
            return action.get();
        }
        var pickup = new FactoryWrenchPickup(context);
        ACTIVE.set(pickup);
        InteractionResult result;
        try {
            result = action.get();
        } finally {
            if (outer == null) {
                ACTIVE.remove();
            } else {
                ACTIVE.set(outer);
            }
        }
        // NeoForge can restore the block after Item.useOn has already returned SUCCESS.
        if (pickup.delivery != null && result.consumesAction()
                && !level.getBlockState(context.getClickedPos()).is(pickup.initial.getBlock())) {
            pickup.delivery.run();
        }
        return result;
    }

    public static void deliver(UseOnContext context, Runnable action) {
        var current = ACTIVE.get();
        if (current == null || current.context != context) {
            action.run();
        } else if (current.delivery == null) {
            current.delivery = action;
        }
    }

    // NeoForge reports even a pure removal as EntityPlaceEvent. Never exempt a placement
    // at another position, replacement by a different block, or a mixed batch of edits.
    static boolean isRemoval(BlockEvent.EntityPlaceEvent event) {
        var current = ACTIVE.get();
        if (current == null || event instanceof BlockEvent.EntityMultiPlaceEvent
                || event.getEntity() != current.context.getPlayer() || event.getLevel() != current.context.getLevel()
                || !event.getPos().equals(current.context.getClickedPos())) {
            return false;
        }
        var before = event.getBlockSnapshot().getState();
        var after = event.getBlockSnapshot().getCurrentState();
        return !before.isAir() && before.is(current.initial.getBlock()) && !after.is(before.getBlock())
            && (after.isAir() || after == before.getFluidState().createLegacyBlock());
    }
}
