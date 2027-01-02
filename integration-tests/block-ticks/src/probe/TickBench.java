package probe;

import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.LongByReference;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod("tick_probe")
@EventBusSubscriber(modid = "tick_probe")
public final class TickBench {
    private static final boolean ENABLED = "disposable".equals(System.getProperty("tickbench"))
        && Files.isRegularFile(Path.of(".tick-test-only"));
    private static final boolean LIFE = "life".equals(System.getProperty("probe.mode"));
    static final boolean TRACK_LOAD = Boolean.getBoolean("probe.load");
    static final ThreadMXBean ALLOCATIONS = Boolean.getBoolean("probe.alloc")
        ? (ThreadMXBean) ManagementFactory.getThreadMXBean() : null;
    static final boolean CROSS = Boolean.getBoolean("probe.cross");
    static final int SPAN = 10;
    static final int WARM = Integer.getInteger("probe.warm", 520);
    static final int N = Integer.getInteger("probe.samples", 1680);
    private static final int CHUNKS = Integer.getInteger("probe.chunks", 16);
    private static final int COLD = Integer.getInteger("probe.cold", 0);
    private static final int FIRST = 40;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private static final BlockPos SOURCE = new BlockPos(1602, 65, 1602);
    private static final int[] calls = new int[N];
    private static final long[] wall = new long[N];
    private static final long[] cycles = new long[N];
    private static final boolean[] schedule = schedule();
    private static final StringBuilder flags = new StringBuilder(N);
    private static Kernel kernel;
    private static Pointer current;
    private static LongByReference cyclesRef;
    private static long cycleStart;
    private static long startBytes, totalBytes;
    private static long startNs;
    private static int n, samples, expected, registered, moved;

    // Optional Windows x64 counter for the server thread, never used by the mod.
    public interface Kernel extends Library {
        Pointer GetCurrentThread();
        Pointer GetCurrentProcess();
        boolean GetSystemTimes(LongByReference idle, LongByReference kernelTime, LongByReference user);
        boolean GetProcessTimes(Pointer process, LongByReference created, LongByReference exit,
                                LongByReference kernelTime, LongByReference user);
        long SetThreadAffinityMask(Pointer thread, long mask);
        boolean QueryThreadCycleTime(Pointer thread, LongByReference result);
    }

    static long cycles(LongByReference result) {
        if (kernel == null) {
            return 0;
        }
        // GetCurrentThread returns a pseudo-handle relative to its caller.
        check(kernel.QueryThreadCycleTime(current, result), "QueryThreadCycleTime");
        return result.getValue();
    }

    static long allocated() {
        if (ALLOCATIONS == null) {
            return 0;
        }
        long bytes = ALLOCATIONS.getCurrentThreadAllocatedBytes();
        check(bytes >= 0, "thread allocation tracking is disabled");
        return bytes;
    }

    // At 10-tick boundaries, outside the timer, subtract the JVM from system
    // activity. A heavy build must not exclude its own slow measurements.
    private static final int[] outside = new int[N / SPAN];
    private static long prevTotal, prevOccupied;

    private static void sampleLoad(int index) {
        var idle = new LongByReference();
        var sys = new LongByReference();
        var user = new LongByReference();
        check(kernel.GetSystemTimes(idle, sys, user), "GetSystemTimes");
        long total = sys.getValue() + user.getValue();
        check(kernel.GetProcessTimes(kernel.GetCurrentProcess(), new LongByReference(), new LongByReference(),
            sys, user), "GetProcessTimes");
        long occupied = total - idle.getValue() - sys.getValue() - user.getValue();
        if (index > 0) {
            check(total > prevTotal, "no CPU sample");
            double fraction = (double) (occupied - prevOccupied) / (total - prevTotal);
            outside[index - 1] = (int) Math.round(10_000 * Math.clamp(fraction, 0.0, 1.0));
        }
        prevTotal = total;
        prevOccupied = occupied;
    }

    // Randomly select ABBA or BAAB across 4 x 10 ticks, including warm-up.
    private static boolean[] schedule() {
        boolean[] result = new boolean[(WARM + N) / SPAN];
        var random = new Random(Long.getLong("probe.seed", 73L));
        for (int i = 0; i < result.length; i += 4) {
            boolean a = random.nextBoolean();
            for (int j = 0; j < 4 && i + j < result.length; j++) {
                result[i + j] = (j == 0 || j == 3) == a;
            }
        }
        return result;
    }

    private static boolean measuring(Level level) {
        return ENABLED && !LIFE && level.dimension() == Level.OVERWORLD && n >= FIRST + WARM && samples < N;
    }

    public static void start(Level level) {
        if (measuring(level)) {
            if (CROSS) {
                flags.append(ContextComparison.epoch() > 0 ? '1' : '0');
            }
            cycleStart = cycles(cyclesRef);
            startBytes = allocated();
            startNs = System.nanoTime();
        } else if (ENABLED && !LIFE) {
            FactoryLoad.start(level);
        }
    }

    public static void finish(Level level, int invocations) {
        if (measuring(level)) {
            wall[samples] = System.nanoTime() - startNs;
            totalBytes += allocated() - startBytes;
            cycles[samples] = cycles(cyclesRef) - cycleStart;
            calls[samples++] = invocations;
        } else if (ENABLED && !LIFE) {
            FactoryLoad.finish(level, invocations);
        }
    }

    private static BlockState create(String id) {
        Block b = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:" + id));
        check(b != Blocks.AIR, id);
        return b.defaultBlockState();
    }

    static void check(boolean ok, String detail) {
        if (!ok) {
            throw new AssertionError(detail);
        }
    }

    private static BlockPos origin(int chunk) {
        return new BlockPos(1602 + (chunk % 4) * 16, 84, 1602 + (chunk / 4) * 16);
    }

    private static void set(ServerLevel w, BlockPos p, BlockState state) {
        check(w.setBlock(p, state, FLAGS) || w.getBlockState(p).equals(state), "Cannot place " + state + " at " + p);
    }

    static void populate(ServerLevel w, BlockPos o) {
        var shaft = create("shaft").setValue(BlockStateProperties.AXIS, Direction.Axis.Z);
        var motor = create("creative_motor").setValue(BlockStateProperties.FACING, Direction.SOUTH);
        for (int z = 0; z < 12; z++) {
            var end = o.offset(11, 0, z);
            set(w, o.offset(0, 0, z), shaft);
            set(w, end, shaft);
            BeltConnectorItem.createBelts(w, o.offset(0, 0, z), end);
        }
        set(w, o.north(), motor);
        var ids = new String[]{"item_vault", "andesite_encased_shaft", "mechanical_crafter", "depot",
            "item_vault", "brass_encased_shaft", "shaft", "andesite_funnel", "chute", "encased_fan",
            "packager", "repackager", "brass_funnel", "fluid_tank", "cogwheel", "depot"};
        for (int i = 0; i < ids.length; i++) {
            var state = create(ids[i]);
            boolean funnel = ids[i].endsWith("funnel");
            boolean facing = funnel || ids[i].endsWith("packager") || ids[i].equals("encased_fan");
            if (facing) {
                state = state.setValue(BlockStateProperties.FACING, Direction.SOUTH);
            }
            if (state.hasProperty(BlockStateProperties.AXIS)) {
                state = state.setValue(BlockStateProperties.AXIS, Direction.Axis.Y);
            }
            for (int z = 0; z < 12; z += (facing ? 3 : 1)) {
                for (int x = 0; x < 12; x++) {
                    var p = o.offset(x, 4 + i * 4, z);
                    if (facing) {
                        if (ids[i].equals("encased_fan")) {
                            if (x % 4 == 0) {
                                set(w, p.north(), motor);
                            }
                        } else {
                            set(w, p.north(), Blocks.BARREL.defaultBlockState());
                        }
                    }
                    if (ids[i].equals("chute")) {
                        set(w, p.below(), Blocks.BARREL.defaultBlockState());
                    }
                    set(w, p, state);
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void census(ServerLevel w) throws Exception {
        Field field = Level.class.getDeclaredField("blockEntityTickers");
        field.setAccessible(true);
        var list = (List<TickingBlockEntity>) field.get(w);
        int valid = 0;
        var types = new TreeMap<String, Integer>();
        for (var ticker : list) {
            if (ticker.isRemoved() || ticker.getPos() == null || !w.shouldTickBlocksAt(ticker.getPos())) {
                continue;
            }
            types.merge(ticker.getType(), 1, Integer::sum);
            valid++;
        }
        if (Boolean.getBoolean("probe.verifyRemoval")) {
            var clazz = Class.forName("net.minecraft.world.level.chunk.LevelChunk$RebindableTickingBlockEntityWrapper");
            var source = clazz.getDeclaredField("dimparallel_factory$originalMachine");
            source.setAccessible(true);
            int hit = 0;
            for (var ticker : list) {
                if (!clazz.isInstance(ticker)) continue;
                var machine = (net.minecraft.world.level.block.entity.BlockEntity)source.get(ticker);
                if (machine != null) {
                    check(machine.isRemoved() == ticker.isRemoved(), "wrong removal");
                    hit++;
                }
            }
            System.out.println("PROBE_REMOVAL active=" + hit + " of " + list.size());
            check(hit > list.size() / 2, "insufficient direct bindings in this fixture");
        }
        var belt = (BeltBlockEntity) w.getBlockEntity(origin(0));
        check(belt != null && belt.beltLength == 12 && belt.getSpeed() != 0, "belt not moving");
        System.out.println("PROBE_CENSUS tick=" + n + " size=" + list.size() + " valid=" + valid
            + " belt=" + belt.beltLength + "/" + belt.getSpeed() + " types=" + types);
        check(valid > CHUNKS * 800, "incomplete fixture");
        check(list.size() - valid >= COLD * 900, "missing out-of-range tickers");
        if (expected != 0) {
            check(valid == expected && registered == list.size(), "changed ticker counts");
        }
        expected = valid;
        registered = list.size();
    }

    private static void finishBench(ServerLevel w) throws Exception {
        FactoryLoad.report();
        if (ALLOCATIONS != null) {
            System.out.println("PROBE_MAIN_ALLOC bytes=" + totalBytes + " ticks=" + samples);
        }
        if (TRACK_LOAD) {
            System.out.println("PROBE_OUTSIDE_BP " + Arrays.toString(outside));
        }
        census(w);
        check(Arrays.stream(wall).min().orElseThrow() > 0, "missing timer");
        check(moved == 32, "initial item transfer");
        if (CROSS) {
            for (int i = 0; i < N; i++) {
                check((flags.charAt(i) == '1') == schedule[(i + WARM) / SPAN], "wrong backing store at " + i);
            }
        }
        int low = Arrays.stream(calls).min().orElseThrow();
        int high = Arrays.stream(calls).max().orElseThrow();
        check(low > 0, "no Create calls");
        System.out.println("PROBE_CALLS min=" + low + " max=" + high
            + " total=" + Arrays.stream(calls).asLongStream().sum());
        System.out.println("PROBE_NS " + Arrays.toString(wall));
        if (CROSS) {
            System.out.println("PROBE_FLAGS " + flags);
        }
        System.out.println("PROBE_CYCLES " + Arrays.toString(cycles));
        Arrays.sort(wall);
        Arrays.sort(cycles);
        System.out.println("PROBE_PASS ticks=" + samples + " median=" + wall[N / 2] + " p95=" + wall[N * 95 / 100]
            + " mean=" + Arrays.stream(wall).average().orElseThrow() + " moved=" + (moved + flowTotal)
            + " cycles=" + cycles[N / 2]);
    }

    static void pin() {
        if (Boolean.getBoolean("probe.pin")) {
            kernel = Native.load("kernel32", Kernel.class);
            current = kernel.GetCurrentThread();
            cyclesRef = new LongByReference();
            long previous = kernel.SetThreadAffinityMask(current, 1L << Integer.getInteger("probe.core", 4));
            check(previous != 0, "pin thread");
            System.out.println("PROBE_PIN previous=" + previous + " cycles=" + cycles(cyclesRef));
        }
    }

    private static void setup(MinecraftServer s, ServerLevel w) {
        pin();
        s.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(0, s);
        s.getGameRules().getRule(GameRules.RULE_DOFIRETICK).set(false, s);
        for (int i = 0; i < CHUNKS; i++) {
            var p = origin(i);
            w.setChunkForced(p.getX() >> 4, p.getZ() >> 4, true);
            w.getChunkAt(p);
        }
        s.tickRateManager().setTickRate(Float.parseFloat(System.getProperty("probe.rate", "20")));
    }

    private static final boolean FLOW = Boolean.getBoolean("probe.flow");
    private static long flowTotal;

    private static void chute(ServerLevel w, BlockPos pos) {
        set(w, pos, Blocks.BARREL.defaultBlockState());
        set(w, pos.below(), create("chute"));
        set(w, pos.below(2), Blocks.BARREL.defaultBlockState());
    }

    private static BarrelBlockEntity barrel(ServerLevel w, BlockPos pos) {
        return (BarrelBlockEntity) w.getBlockEntity(pos);
    }

    // At each boundary, drain the previous batch and refill outside the timed region.
    private static void transfer(ServerLevel w) {
        for (int i = 0; i < CHUNKS; i++) {
            for (int j = 0; j < 32; j++) {
                var pos = origin(i).offset(j % 8, -10, j / 8);
                if (n == FIRST) {
                    chute(w, pos);
                } else {
                    var output = barrel(w, pos.below(2));
                    var items = output.removeItem(0, 64);
                    check(items.is(Items.IRON_INGOT) && items.getCount() == 32
                        && output.isEmpty() && barrel(w, pos).isEmpty(), "incorrect delivery at " + pos);
                    flowTotal += items.getCount();
                }
                if (samples < N) {
                    barrel(w, pos).setItem(0, new ItemStack(Items.IRON_INGOT, 32));
                }
            }
        }
    }

    // Optional handshake for two independent loopback processes. Wait before building
    // the scene so even a slow bootstrap does not affect the measured interval.
    private static void startTogether() throws Exception {
        String peer = System.getProperty("probe.peer");
        if (peer == null) return;
        var here = Path.of("").toAbsolutePath().normalize();
        var key = here.getFileName().toString();
        check(key.matches("twin_[A-Za-z0-9]+") && peer.matches("twin_[A-Za-z0-9]+")
            && !peer.equals(key), "invalid test pair");
        var other = here.resolveSibling(peer);
        check(Files.isRegularFile(here.resolve(".tick-test-only")) && Files.isRegularFile(other.resolve(".tick-test-only"))
            && !Files.isSymbolicLink(other) && !Files.isSameFile(here, other), "unmarked test pair");
        Files.createFile(here.resolve(".tick-ready"));
        long start = System.nanoTime();
        while (!Files.isRegularFile(other.resolve(".tick-ready"))) {
            check(System.nanoTime() - start < 25_000_000_000L, "test peer unavailable");
            Thread.sleep(10);
        }
        System.out.println("PROBE_PEER " + peer + " waitMs=" + (System.nanoTime() - start) / 1_000_000L);
    }

    private static void run(MinecraftServer s) throws Exception {
        var w = s.overworld();
        if (n == 1) {
            check(CHUNKS >= 1 && CHUNKS <= 24 && COLD >= 0 && COLD <= 8 && WARM >= 100, "fixture size");
            check(COLD <= 4 || (CHUNKS >= 4 && CHUNKS % 4 == 0), "use a full last row of chunks");
            check(N > 0 && (!CROSS || (N % 40 == 0 && WARM % 40 == 0)), "incomplete paired sample");
            check(!FLOW || (WARM + N) % 100 == 0, "incomplete transfer cycle");
            System.out.println("PROBE_BEGIN mode=bench java=" + System.getProperty("java.version")
                + " chunks=" + CHUNKS + " cold=" + COLD + " flow=" + FLOW + " warm=" + WARM);
            startTogether();
            setup(s, w);
            check(!TRACK_LOAD || (kernel != null && N % SPAN == 0 && !CROSS),
                "load requires pinned whole-JAR runs");
            if (CROSS) {
                ContextComparison.install(s.getRecipeManager());
            }
        }
        if (CROSS && n >= FIRST && n < FIRST + WARM + N && (n - FIRST) % SPAN == 0) {
            int block = (n - FIRST) / SPAN;
            ContextComparison.select(block, schedule[block]);
        }
        if (n == 5) {
            FactoryLoad.setup(s);
        }
        if (n >= 10 && n < 10 + CHUNKS) {
            populate(w, origin(n - 10));
        }
        if (n >= 10 + CHUNKS && n < 10 + CHUNKS + COLD) {
            int i = n - 10 - CHUNKS;
            var p = i < 4 ? origin(i).north(32) : origin(CHUNKS - 4 + i - 4).south(32);
            check(!w.shouldTickBlocksAt(p), "cold chunk is ticking");
            populate(w, p);
        }
        if (n == FIRST) {
            chute(w, SOURCE);
            barrel(w, SOURCE).setItem(0, new ItemStack(Items.IRON_INGOT, 32));
        }
        if (FLOW && n >= FIRST && (n - FIRST) % 100 == 0) {
            transfer(w);
        }
        if (n == FIRST + 90) {
            census(w);
            moved = barrel(w, SOURCE.below(2)).getItem(0).getCount();
            check(moved == 32, "transfer " + moved);
        }
        if (TRACK_LOAD && n >= FIRST + WARM && samples % SPAN == 0) {
            sampleLoad(samples / SPAN);
            if (samples < N) {
                FactoryLoad.setWindow(samples / SPAN);
            }
        }
        if (n == FIRST + WARM) {
            FactoryLoad.begin();
            System.out.println("PROBE_WARMED");
        }
        if (samples == N) {
            finishBench(w);
            s.halt(false);
        }
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Pre event) {
        if (!ENABLED) {
            return;
        }
        n++;
        try {
            if (LIFE && Boolean.getBoolean("probe.kinetic")) {
                if (n == 8) {
                    pin();
                    KineticCheck.run(event.getServer(), Boolean.getBoolean("probe.expectRace"));
                    event.getServer().halt(false);
                }
            } else if (LIFE && Boolean.getBoolean("probe.film")) {
                if (n == 8) {
                    pin();
                    FilmPrinterCheck.run(event.getServer().overworld(), Boolean.getBoolean("probe.expectRace"));
                    event.getServer().halt(false);
                }
            } else if (LIFE) {
                Lifecycle.run(event.getServer(), n);
            } else {
                run(event.getServer());
            }
        } catch (Throwable failure) {
            System.out.println("PROBE_FAIL tick=" + n + " " + failure);
            failure.printStackTrace();
            event.getServer().halt(false);
        }
    }
}
