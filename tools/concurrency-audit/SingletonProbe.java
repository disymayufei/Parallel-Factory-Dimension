package probe;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.mojang.authlib.GameProfile;
import dev.ftb.mods.ftbquests.quest.ServerQuestFile;
import dev.ftb.mods.ftbultimine.FTBUltimine;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.*;
import net.olafski.fastleafdecay.FldScheduler;

/** Only installed in disposable servers with the dependencies present. */
@EventBusSubscriber(modid = "flush_probe")
public final class SingletonProbe {
    private static int tick;
    private static FldScheduler leaves;
    private static final AtomicInteger scheduled = new AtomicInteger();
    private static final AtomicInteger faults = new AtomicInteger();
    private static final BlockPos LOG = new BlockPos(8, 71, 9);
    private static ServerLevel other;
    private static boolean entered, kept;

    private static Object value(Object self, String field) throws Exception {
        var declared = self.getClass().getDeclaredField(field);
        declared.setAccessible(true);
        return declared.get(self);
    }

    @SubscribeEvent
    public static void level(LevelTickEvent.Pre event) {
        if (tick == 43 && event.getLevel() instanceof ServerLevel level && DimensionTickCoordinator.isParallelThread()
                && level.dimension().location().getPath().startsWith("factory/")) {
            for (int i = 0; i < 2048; i++) {
                try {
                    leaves.schedule(level, new BlockPos(i % 16, 64 + i / 256, i / 16 % 16), 4);
                } catch (IndexOutOfBoundsException ex) {
                    faults.incrementAndGet();
                }
            }
            scheduled.incrementAndGet();
        }
    }

    private static ServerPlayer player(ServerLevel level, String name) {
        return new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), name), ClientInformation.createDefault());
    }

    @SubscribeEvent
    public static void broken(BlockEvent.BreakEvent event) {
        if (other != null && event.getPos().equals(LOG.above()) && !entered) {
            entered = true;
            var drop = new ItemEntity(other, 7.5, 72, 7.5, new ItemStack(Items.DIAMOND));
            FTBUltimine.getInstance().entityJoinedWorld(drop, other);
            kept = !drop.getItem().isEmpty();
            drop.discard();
        }
    }

    @SubscribeEvent
    public static void pre(ServerTickEvent.Pre event) throws Exception {
        if (++tick == 43) {
            leaves = new FldScheduler();
        }
        if (tick != 44) {
            return;
        }
        var planned = (List<?>) value(leaves, "plannedUpdates");
        boolean pass = scheduled.get() == 10 && planned.size() == 20480 && !planned.contains(null);
        System.out.println("LEAVES_" + (pass ? "PASS" : "FAIL") + " worlds=" + scheduled + " size=" + planned.size() + " faults=" + faults);
        var levels = new ArrayList<ServerLevel>();
        for (var level : event.getServer().getAllLevels()) {
            if (level.dimension().location().getPath().startsWith("factory/")) {
                levels.add(level);
            }
        }
        var a = player(levels.get(0), "ProbeOne");
        var b = player(levels.get(1), "ProbeTwo");
        var file = new ServerQuestFile(event.getServer());
        boolean[] correct = new boolean[3];
        var worker = Executors.newSingleThreadExecutor();
        try {
            file.withPlayerContext(a, () -> {
                try {
                    worker.submit(() -> {
                        correct[0] = file.getCurrentPlayer() == null;
                        file.withPlayerContext(b, () -> correct[1] = file.getCurrentPlayer() == b);
                        correct[2] = file.getCurrentPlayer() == null;
                    }).get(3, TimeUnit.SECONDS);
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });
        } finally {
            worker.shutdownNow();
        }
        System.out.println("QUEST_" + (correct[0] && correct[1] && correct[2] && file.getCurrentPlayer() == null ? "PASS" : "FAIL"));
        var sync = com.mrcrayfish.framework.entity.sync.SyncedEntityData.instance();
        var logs = dev.ftb.mods.ftbultimine.integration.acceldecay.LogBreakTracker.INSTANCE;
        var graves = com.lothrazar.simpletomb.data.DeathHelper.INSTANCE;
        for (var pair : Map.of(sync, "pendingEntitiesForSync", logs, "lastLogBroken", graves, "lastGraveList",
                FTBUltimine.getInstance(), "cachedDataMap").entrySet()) {
            System.out.println("INSTANCE " + pair.getValue() + " " + value(pair.getKey(), pair.getValue()).getClass().getName());
        }
        var level = event.getServer().overworld();
        var p = player(level, "ProbeMiner");
        // Ultimine sends a selection update after mining. Keep it in a disconnected test connection.
        p.connection = new ServerGamePacketListenerImpl(event.getServer(), new Connection(PacketFlow.SERVERBOUND), p,
                CommonListenerCookie.createInitial(p.getGameProfile(), false)) {
            @Override
            public void send(net.minecraft.network.protocol.Packet<?> packet) {
                // The disposable player has no client.
            }
        };
        level.setBlockAndUpdate(LOG, Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(LOG.above(), Blocks.OAK_LOG.defaultBlockState());
        p.moveTo(8.5, 70, 6.5, 0, 0);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_AXE));
        var mod = FTBUltimine.getInstance();
        mod.getOrCreatePlayerData(p).setPressed(true);
        other = levels.get(0);
        try {
            mod.blockBroken(level, LOG, level.getBlockState(LOG), p, null);
        } finally {
            other = null;
        }
        System.out.println("MINING_" + (entered && kept && level.isEmptyBlock(LOG.above()) ? "PASS" : "FAIL") + " entered=" + entered + " kept=" + kept
                + " logBroken=" + level.isEmptyBlock(LOG.above()));
    }
}
