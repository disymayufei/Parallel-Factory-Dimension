package cn.disy920.dimparallel_factory.factory.travel;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.PortalProcessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.block.state.BlockState;

public final class FactoryPortals {
    private static final ThreadLocal<Boolean> PORTAL_CONTACT = new ThreadLocal<>();

    private FactoryPortals() {}

    public static boolean disabledIn(Level level) {
        return level instanceof ServerLevel server && DimensionTickCoordinator.serverFeaturesEnabled()
            && server.getChunkSource().getGenerator() instanceof FactoryChunkGenerator;
    }

    public static boolean isPortal(BlockState state) {
        return state.getBlock() instanceof Portal || state.is(BlockTags.PORTALS);
    }

    public static boolean isEndExit(Level origin, PortalProcessor processor) {
        return origin.dimension() == Level.END && processor != null && processor.isSamePortal((Portal) Blocks.END_PORTAL);
    }

    public static boolean inPortalContact() {
        return PORTAL_CONTACT.get() != null;
    }

    /** 部分带传送门标签的方块在碰撞回调中直接传送实体，不经过 PortalProcessor。 */
    public static void runContact(Runnable contact) {
        if (inPortalContact()) {
            contact.run();
            return;
        }
        PORTAL_CONTACT.set(true);
        try {
            contact.run();
        } finally {
            PORTAL_CONTACT.remove();
        }
    }
}
