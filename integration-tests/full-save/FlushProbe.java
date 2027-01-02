package probe;

import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import cn.disy920.dimparallel_factory.core.FullSaveBatch;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Standalone test mod. Run only in an isolated test world. */
@Mod("flush_probe")
@EventBusSubscriber(modid = "flush_probe")
public class FlushProbe {
    private static final BlockPos POS = new BlockPos(-18, 78, 21);
    public static final ChunkPos CHUNK = new ChunkPos(POS);
    public static volatile boolean armed;
    private static final AtomicInteger running = new AtomicInteger();
    private static final AtomicInteger peak = new AtomicInteger();
    private static final AtomicInteger writes = new AtomicInteger();
    private static final AtomicBoolean fail = new AtomicBoolean();
    private static int ticks;
    private static List<ServerLevel> levels;

    public static void delay() throws IOException {
        peak.accumulateAndGet(running.incrementAndGet(), Math::max);
        writes.incrementAndGet();
        try {
            Thread.sleep(180);
            if (fail.compareAndSet(true, false)) {
                throw new IOException("INJECTED_FLUSH_FAILURE");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        } finally {
            running.decrementAndGet();
        }
    }

    private static void check(boolean ok, String reason) {
        if (!ok) {
            throw new AssertionError(reason);
        }
    }

    private static void sample(MinecraftServer server, boolean overlap, boolean fault) {
        DimParallelConfig.overlapChunkWrites = overlap;
        for (var level : levels) {
            level.getChunkAt(POS).setUnsaved(true);
        }
        fail.set(fault);
        peak.set(0);
        writes.set(0);
        armed = true;
        long start = System.nanoTime();
        try {
            if (fault) {
                check(!server.saveEverything(true, true, true), "false success");
            } else {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "save-all flush");
            }
        } catch (java.util.concurrent.CompletionException e) {
            if (!fault || !e.toString().contains("INJECTED_FLUSH_FAILURE")) {
                throw e;
            }
        } finally {
            armed = false;
        }
        System.out.printf("FLUSH overlap=%s fault=%s peak=%d writes=%d ms=%d%n", overlap, fault,
            peak.get(), writes.get(), (System.nanoTime() - start) / 1_000_000);
        check(!FullSaveBatch.active() && running.get() == 0, "unfinished writes or leaked scope");
        if (fault) {
            check(!fail.get() && levels.stream().anyMatch(l -> l.getChunkAt(POS).isUnsaved()), "retry lost");
        } else {
            check(writes.get() == levels.size(), "skipped or duplicate writes");
            check(overlap ? peak.get() > 1 : peak.get() == 1, "unexpected concurrency");
        }
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Pre event) {
        var server = event.getServer();
        try {
            if (++ticks == 3) {
                String id = FactoryRuntime.require(server).ensureOwned(new UUID(42, 1));
                var key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id));
                levels = List.of(server.overworld(), server.getLevel(Level.NETHER),
                    FactoryRuntime.loader(server).load(key).orElseThrow());
                for (var world : levels) {
                    world.setChunkForced(CHUNK.x, CHUNK.z, true);
                    world.getChunkAt(POS);
                }
            }
            if (ticks != 40) {
                return;
            }
            Path marker = Path.of("reopen.flag");
            if (Files.exists(marker)) {
                for (var world : levels) {
                    check(world.getBlockState(POS).is(Blocks.GOLD_BLOCK), "missing block " + world.dimension());
                }
                System.out.println("FLUSH_REOPEN_PASS");
            } else {
                server.saveEverything(true, true, true);
                sample(server, false, false);
                sample(server, true, false);
                sample(server, true, true);
                for (var world : levels) {
                    world.setBlockAndUpdate(POS, Blocks.GOLD_BLOCK.defaultBlockState());
                }
                check(server.saveEverything(true, true, true), "recovery failed");
                Files.createFile(marker);
                System.out.println("FLUSH_PASS");
            }
            server.halt(false);
        } catch (Throwable failure) {
            System.out.println("FLUSH_FAIL " + failure);
            failure.printStackTrace();
            server.halt(false);
        }
    }
}
