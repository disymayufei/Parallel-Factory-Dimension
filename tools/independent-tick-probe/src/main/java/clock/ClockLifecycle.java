package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.performance.FactoryHeatControl;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Exercise the real factory heat controller and unload path with the ordinary scheduler. */
public final class ClockLifecycle {
    private static String id;
    private static long start, overworldStart, armed, savedTime;
    private static int trialStart, unloaded, reloaded;
    private static boolean requested;
    private static final BlockPos water = chest.west(5);
    private static volatile long unpackTime = -1, due = -1;

    public static void unpacked(ServerLevel level, LevelChunk chunk) {
        RestartProbe.unpacked(level, chunk);
        if (unloaded == 0 || level.dimension() != slow.dimension() || !chunk.getPos().equals(new net.minecraft.world.level.ChunkPos(button))) {
            return;
        }
        var queue = (LevelChunkTicks<?>)chunk.getBlockTicks();
        queue.getAll().filter(t -> button.equals(t.pos()) && t.type() == Blocks.STONE_BUTTON).findFirst().ifPresent(t -> {
            unpackTime = level.getGameTime();
            due = t.triggerTick();
            log("UNPACK time=" + unpackTime + " due=" + due + " remaining=" + (due - unpackTime));
        });
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what + " at round " + ticks);
        }
    }

    static void tick(MinecraftServer server) throws Exception {
        check(ticks < 800, "lifecycle timeout");
        if (ticks < 8) {
            return;
        }
        var service = FactoryRuntime.require(server);
        var loader = FactoryRuntime.loader(server);
        check(IndependentFactories.enabled() == managed, "wrong scheduler");
        if (slow != null && server.getLevel(slow.dimension()) == slow) {
            IndependentFactories.acquire(slow);
        }
        if (ticks == 8) {
            id = service.ensureOwned(actor);
            service.heatLock(id, 1);
            slow = load(server, id);
            start = slow.getGameTime();
            overworldStart = server.overworld().getGameTime();
            check(start == overworldStart, "migration");
            ((Container)slow.getBlockEntity(chest.above())).setItem(0, new ItemStack(Items.COBBLESTONE, 64));
            armButton();
            slow.setBlockAndUpdate(water, Blocks.WATER.defaultBlockState());
            return;
        }
        if (ticks <= 48) {
            check(slow.getGameTime() == start && items(slow, chest) == 0, "frozen time or hopper");
            check(powered(), "button expired during lock");
            check(slow.getFluidState(water.below()).isEmpty(), "flow during lock");
            if (ticks == 48) {
                check(server.overworld().getGameTime() == overworldStart + 40, "overworld drift");
                log("FROZEN main=40 local=0 moved=0");
                FactoryHeatControl.trial(server, actor, id);
                trialStart = ticks;
            }
            return;
        }
        if (!requested) {
            int rounds = ticks - trialStart;
            long local = slow.getGameTime() - start;
            if (rounds <= 76 && rounds % 4 == 0) {
                check(local == rounds / 4, "quarter speed");
            }
            if (armed == 0) {
                check(powered() == (local < 20), "trial button at " + local);
                check(slow.getFluidState(water.below()).isEmpty() == (local < 5), "water at " + local);
            } else {
                check(powered(), "second pulse ended before unload");
            }
            if (rounds == 84) {
                check(local >= 21 && local <= 24 && items(slow, chest) > 0, "half speed");
                log("TRIAL main=" + rounds + " local=" + local + " button=20 water=5 moved=" + items(slow, chest));
            }
            if (service.heatLock(id) == 0 && rounds > 100) {
                if (armed == 0) {
                    armButton();
                    armed = slow.getGameTime();
                } else if (slow.getGameTime() - armed == (managed ? 7 : 6)) {
                    loader.requestUnload(slow.dimension(), actor);
                    requested = true;
                }
            }
            return;
        }
        if (unloaded == 0) {
            if (loader.isClosing(slow.dimension())) {
                return;
            }
            check(server.getLevel(slow.dimension()) == null, "unload");
            savedTime = slow.getGameTime();
            check(savedTime - armed == 7, "remaining delay");
            unloaded = ticks;
            return;
        }
        if (ticks - unloaded < 40) {
            return;
        }
        if (reloaded == 0) {
            var old = slow;
            slow = loader.load(old.dimension()).orElseThrow();
            slow.getChunkAt(button);
            check(slow != old && slow.getGameTime() == savedTime, "clock restore");
            check(powered(), "button restore");
            reloaded = ticks;
            log("RELOADED time=" + savedTime + " remaining=" + (armed + 20 - savedTime));
            return;
        }
        long now = slow.getGameTime();
        check(now == savedTime + ticks - reloaded, "clock drift after reload");
        if (due < 0) {
            check(powered() && ticks - reloaded < 100, "chunk failed to resume");
            return;
        }
        check(due - unpackTime == 13, "stored button delay");
        check(powered() == (now < due), "reload button at " + now + " expected " + due);
        if (now > due) {
            check(items(slow, chest) + items(slow, chest.above()) == 64, "inventory total");
            log("LIFECYCLE PASS before=7 after=13 total=64 chunkWarmup=" + (unpackTime - savedTime));
            log("DONE");
            server.halt(false);
        }
    }

    private static boolean powered() {
        return slow.getBlockState(button).getValue(BlockStateProperties.POWERED);
    }
}
