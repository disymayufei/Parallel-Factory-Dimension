package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryChunkPins;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import java.nio.file.Files;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.ticks.LevelChunkTicks;

/** The recovery pass is a second JVM started with a copy of the first pass's world directory. */
final class RestartProbe {
    private static volatile long unpacked = -1, due = -1;
    private static long armed;
    private static int release, initialCount;

    static void unpacked(ServerLevel level, LevelChunk chunk) {
        if (!mode.equals("managed-restart-load") || !chunk.getPos().equals(new ChunkPos(button))
                || !level.dimension().location().getPath().equals("factory/" + actor.toString().replace("-", ""))) {
            return;
        }
        var queue = (LevelChunkTicks<?>)chunk.getBlockTicks();
        queue.getAll().filter(t -> button.equals(t.pos()) && t.type() == Blocks.STONE_BUTTON).findFirst().ifPresent(t -> {
            unpacked = level.getGameTime();
            due = t.triggerTick();
            log("RESTART unpacked=" + unpacked + " remaining=" + (due - unpacked));
        });
    }

    static void tick(MinecraftServer server) throws Exception {
        check(ticks < 1500, "restart test timed out");
        var file = server.getWorldPath(LevelResource.ROOT).resolve("clock-probe-saved-time.txt");
        if (mode.equals("managed-restart-save")) {
            if (ticks == 8) {
                check(!Files.exists(file), "needs an unused test world");
                slow = load(server, FactoryRuntime.require(server).ensureOwned(actor));
            }
            if (ticks < 105) {
                return;
            }
            IndependentFactories.acquire(slow);
            if (armed == 0) {
                if (!slow.isPositionEntityTicking(chest)) {
                    return;
                }
                ((Container)slow.getBlockEntity(chest.above())).setItem(0, new ItemStack(Items.IRON_INGOT, 64));
                armButton();
                armed = slow.getGameTime();
            } else if (slow.getGameTime() - armed >= 7) {
                check(slow.getGameTime() == armed + 7 && powered(), "missed save window");
                check(total() == 64, "pre-save inventory");
                Files.writeString(file, Long.toString(slow.getGameTime()));
                log("RESTART SAVE clock=" + slow.getGameTime() + " remaining=13 total=64");
                log("DONE");
                server.halt(false);
            }
            return;
        }
        var loader = FactoryRuntime.loader(server);
        if (ticks == 1) {
            long expected = Long.parseLong(Files.readString(file));
            var id = FactoryRuntime.require(server).ensureOwned(actor);
            slow = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id)));
            check(slow != null, "forced level not restored on startup");
            check(slow.getGameTime() == expected, "saved clock changed while stopped");
            initialCount = loader.loadedOrStarting();
            log("RESTART LOAD clock=" + slow.getGameTime() + " overworld=" + server.overworld().getGameTime());
            return;
        }
        if (release == 0) {
            check(ticks < 180, "scheduled button did not recover");
            if (due == -1) {
                return;
            }
            IndependentFactories.acquire(slow);
            check(due - unpacked == 13 && powered() == (slow.getGameTime() < due), "wrong button delay");
            if (slow.getGameTime() < due + 5) {
                return;
            }
            check(total() == 64 && items(slow, chest) > 0, "stopped hopper");
            slow.setChunkForced(0, 0, false);
            FactoryChunkPins.TICKETS.forceChunk(slow, BlockPos.ZERO, 0, 0, false, true);
            release = ticks;
            log("RESTART unpinned=" + ticks);
            return;
        }
        if (server.getLevel(slow.dimension()) == null) {
            check(ticks >= 600 && !IndependentFactories.busy(slow), "unloaded too soon");
            check(loader.loadedOrStarting() == initialCount - 1, "capacity leak");
            var old = slow;
            slow = loader.load(slow.dimension()).orElseThrow();
            check(slow != old && slow.getGameTime() == old.getGameTime(), "idle clock restore");
            slow.getChunkAt(chest);
            check(total() == 64 && !powered(), "idle reload");
            log("RESTART PASS idleReleased=" + ticks + " total=64 restoredDelay=13");
            log("DONE");
            server.halt(false);
        }
    }

    private static boolean powered() {
        return slow.getBlockState(button).getValue(BlockStateProperties.POWERED);
    }

    private static int total() {
        return items(slow, chest) + items(slow, chest.above());
    }

    private static void check(boolean ok, String reason) {
        if (!ok) {
            throw new AssertionError(reason + " at round " + ticks);
        }
    }
}
