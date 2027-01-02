package probe;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryChunkPins;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import com.sun.jna.ptr.LongByReference;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import static probe.TickBench.check;

/** Real independent factory clocks, each running its own copy of the Create fixture. */
@EventBusSubscriber(modid = "tick_probe")
public final class FactoryLoad {
    private static final int WORKERS = Integer.getInteger("probe.workers", 0);
    private static final int CHUNKS = Integer.getInteger("probe.factoryChunks", 3);
    private static final Map<ServerLevel, FactoryLoad> worlds = new ConcurrentHashMap<>();
    private static final AtomicReference<Throwable> failure = new AtomicReference<>();
    private static volatile boolean measuring;
    private static volatile int window;

    private final LongByReference counter = new LongByReference();
    private int phase;
    private long start, startCycles;
    private long startBytes, bytes;
    private long wall, cycles, calls;
    private final long[] blockNs = new long[TickBench.N / TickBench.SPAN];
    private final long[] blockCycles = new long[blockNs.length];
    private final long[] blockCalls = new long[blockNs.length];
    private final int[] blockTicks = new int[blockNs.length];
    private int epoch;
    private int ticks;
    private volatile int valid;
    private boolean running;

    static void setup(MinecraftServer server) throws Exception {
        check(WORKERS >= 0 && WORKERS <= 8 && CHUNKS >= 1 && CHUNKS <= 4, "factory fixture size");
        for (int i = 0; i < WORKERS; i++) {
            String id = FactoryRuntime.require(server).ensureOwned(new UUID(0x5FABCDE0L, i + 101));
            var key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id));
            var level = FactoryRuntime.loader(server).load(key).orElseThrow();
            for (int j = 0; j < CHUNKS; j++) {
                int x = j % 2;
                int z = j / 2;
                level.setChunkForced(x, z, true);
                FactoryChunkPins.TICKETS.forceChunk(level, BlockPos.ZERO, x, z, true, true);
                level.getChunk(x, z);
            }
            worlds.put(level, new FactoryLoad());
        }
    }

    @SubscribeEvent
    public static void populate(LevelTickEvent.Post event) {
        if (WORKERS == 0 || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        var test = worlds.get(level);
        if (test == null) {
            return;
        }
        int i = ++test.phase - 12;
        if (i == 55) {
            try {
                var field = Level.class.getDeclaredField("blockEntityTickers");
                field.setAccessible(true);
                int valid = 0;
                for (var candidate : (List<?>) field.get(level)) {
                    var ticker = (TickingBlockEntity) candidate;
                    if (!ticker.isRemoved() && ticker.getPos() != null && level.shouldTickBlocksAt(ticker.getPos())) {
                        valid++;
                    }
                }
                check(valid > 800 * CHUNKS, "factory ticker count " + valid);
                test.valid = valid;
            } catch (Throwable err) {
                failure.compareAndSet(null, err);
            }
        }
        if (i >= 0 && i < CHUNKS) {
            try {
                TickBench.populate(level, new BlockPos(2 + (i % 2) * 16, 84, 2 + (i / 2) * 16));
            } catch (Throwable err) {
                failure.compareAndSet(null, err);
            }
        }
    }

    static void setWindow(int index) {
        window = index;
    }

    static void begin() {
        measuring = true;
    }

    static void start(Level level) {
        if (WORKERS > 0 && measuring) {
            var test = worlds.get(level);
            if (test != null && IndependentFactories.independentWorker()) {
                test.running = true;
                if (TickBench.CROSS) {
                    test.epoch = ContextComparison.epoch();
                } else if (TickBench.TRACK_LOAD) {
                    test.epoch = window;
                }
                test.startCycles = TickBench.cycles(test.counter);
                test.startBytes = TickBench.allocated();
                test.start = System.nanoTime();
            }
        }
    }

    static void finish(Level level, int invocations) {
        if (WORKERS > 0) {
            var test = worlds.get(level);
            if (test != null && test.running) {
                long elapsed = System.nanoTime() - test.start;
                long allocated = TickBench.allocated() - test.startBytes;
                long spent = TickBench.cycles(test.counter) - test.startCycles;
                test.running = false;
                synchronized (test) {
                    test.wall += elapsed;
                    test.bytes += allocated;
                    test.cycles += spent;
                    test.ticks++;
                    test.calls += invocations;
                    if ((TickBench.CROSS && test.epoch == ContextComparison.epoch())
                            || (TickBench.TRACK_LOAD && test.epoch == window)) {
                        int index = TickBench.CROSS ? Math.abs(test.epoch) - 1 - TickBench.WARM / TickBench.SPAN
                            : test.epoch;
                        test.blockTicks[index]++;
                        test.blockCalls[index] += invocations;
                        test.blockNs[index] += elapsed;
                        test.blockCycles[index] += spent;
                    }
                }
            }
        }
    }

    static void report() {
        measuring = false;
        if (WORKERS == 0) {
            return;
        }
        if (failure.get() != null) {
            throw new AssertionError("failed to populate factories", failure.get());
        }
        int ticks = 0;
        long wall = 0;
        long bytes = 0;
        long cycles = 0;
        long calls = 0;
        long[] blockCalls = new long[TickBench.N / TickBench.SPAN];
        long[] blockNs = new long[TickBench.N / TickBench.SPAN];
        long[] blockCycles = new long[blockNs.length];
        int[] blockTicks = new int[blockNs.length];
        for (var test : worlds.values()) {
            synchronized (test) {
                check(test.ticks >= 50, "insufficient independent ticks: " + test.ticks);
                check(test.valid > 0, "inactive factory");
                ticks += test.ticks;
                wall += test.wall;
                bytes += test.bytes;
                cycles += test.cycles;
                calls += test.calls;
                for (int i = 0; i < blockNs.length; i++) {
                    blockNs[i] += test.blockNs[i];
                    blockCycles[i] += test.blockCycles[i];
                    blockTicks[i] += test.blockTicks[i];
                    blockCalls[i] += test.blockCalls[i];
                }
            }
        }
        if (TickBench.CROSS || TickBench.TRACK_LOAD) {
            System.out.println("PROBE_FACTORY_CALLS " + Arrays.toString(blockCalls));
            System.out.println("PROBE_FACTORY_TICKS " + Arrays.toString(blockTicks));
            System.out.println("PROBE_FACTORY_NS " + Arrays.toString(blockNs));
            System.out.println("PROBE_FACTORY_CYCLES " + Arrays.toString(blockCycles));
        }
        check(calls > 0, "no Create calls in factories");
        if (TickBench.ALLOCATIONS != null) {
            System.out.println("PROBE_WORKER_ALLOC bytes=" + bytes + " ticks=" + ticks);
        }
        System.out.println("PROBE_FACTORIES workers=" + worlds.size() + " chunks=" + CHUNKS
            + " active=" + worlds.values().stream().mapToInt(t -> t.valid).sum()
            + " calls=" + calls + " ticks=" + ticks + " meanNs=" + wall / ticks + " meanCycles=" + cycles / ticks);
    }
}
