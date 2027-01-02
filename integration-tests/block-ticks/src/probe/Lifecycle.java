package probe;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryChunkPins;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import com.illusivesoulworks.polymorph.api.common.base.IRecipeContext;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.ReportedException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import static probe.TickBench.check;

@EventBusSubscriber(modid = "tick_probe")
public final class Lifecycle {
    private static final int WORLDS = 8;
    private static final int SIZE = 7300;
    private static final int START = 12;
    private static final int END = 170;
    private static final boolean RECIPES = Boolean.getBoolean("probe.recipes");
    private static final BlockPos POS = new BlockPos(5, 80, 5);
    private static final BlockPos HOPPER = new BlockPos(8, 80, 8);
    private static final Map<ServerLevel, Lifecycle> tests = new ConcurrentHashMap<>();
    private static final AtomicReference<Throwable> failure = new AtomicReference<>();
    private static final AtomicInteger done = new AtomicInteger();
    private static final AtomicBoolean fault = new AtomicBoolean();

    private final ServerLevel level;
    private final boolean factory;
    private int phase, seen, calls, checks, reads, observations, wrongContext, matchedSampleErrors;
    private TickingBlockEntity wrapper;
    private boolean independent;

    private Lifecycle(ServerLevel level, boolean factory) {
        this.level = level;
        this.factory = factory;
        level.setChunkForced(0, 0, true);
        if (factory) {
            FactoryChunkPins.TICKETS.forceChunk(level, BlockPos.ZERO, 0, 0, true, true);
        }
        level.getChunkAt(POS);
        tests.put(level, this);
    }

    static void run(MinecraftServer server, int n) throws Exception {
        if (n == 5) {
            if (Boolean.getBoolean("probe.bio")) {
                BioTechCheck.run(server, Boolean.getBoolean("probe.expectRace"));
            }
            if (Boolean.getBoolean("probe.clock")) {
                ClockQueueCheck.run(server.overworld());
            }
            new Lifecycle(server.overworld(), false);
            for (int i = 0; i < WORLDS; i++) {
                String id = FactoryRuntime.require(server).ensureOwned(new UUID(0x57ABCDE0L, i + 101));
                var key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id));
                new Lifecycle(FactoryRuntime.loader(server).load(key).orElseThrow(), true);
            }
        }
        if (n > 1500 || failure.get() != null) {
            throw new AssertionError("world tests incomplete: " + done.get(), failure.get());
        }
        if (done.get() == WORLDS + 1) {
            checkWorkerScopes(server);
            if (RECIPES) {
                int total = tests.values().stream().mapToInt(t -> t.observations).sum();
                int wrong = tests.values().stream().mapToInt(t -> t.wrongContext).sum();
                int matched = tests.values().stream().mapToInt(t -> t.matchedSampleErrors).sum();
                System.out.println("PROBE_CONTEXT observations=" + total + " mismatches=" + wrong
                    + " first900000=" + matched);
                check(tests.values().stream().allMatch(t -> t.observations > 100_000), "insufficient context coverage");
                check(Boolean.getBoolean("probe.expectRace") ? wrong > 0 : wrong == 0, "context mismatches " + wrong);
            }
            if (Boolean.getBoolean("probe.verifyOwner")) {
                var manager = server.getRecipeManager();
                var field = manager.getClass().getDeclaredField("dimparallel_factory$recipeContext");
                field.setAccessible(true);
                Object slot = field.get(manager);
                var ownerField = slot.getClass().getDeclaredField("owner");
                ownerField.setAccessible(true);
                var owner = (java.lang.ref.WeakReference<?>) ownerField.get(slot);
                check(owner != null && owner.get() == Thread.currentThread(), "missing server thread slot");
                check(((ThreadLocal<?>) slot).get() == null, "server context not cleared");
                System.out.println("PROBE_OWNER server thread slot bound and clear");
            }
            if (Boolean.getBoolean("probe.failedRecipe")) {
                failedRecipe(server.overworld());
            }
            System.out.println("PROBE_PASS lifecycle worlds=" + done
                + " workers=" + tests.values().stream().filter(t -> t.independent).count()
                + " checks=" + tests.values().stream().mapToInt(t -> t.checks).sum()
                + " calls=" + tests.values().stream().mapToInt(t -> t.calls).sum());
            server.halt(false);
        }
    }

    private static void failedRecipe(ServerLevel level) throws Exception {
        var pos = new BlockPos(1, 90, 1);
        var machine = (BeaconBlockEntity) level.getBlockEntity(pos);
        var context = (IRecipeContext) level.getRecipeManager();
        check(machine != null && context.polymorph$getContext() == null, "dirty context before throw");
        var marker = new AtomicReference<IllegalArgumentException>();
        BlockEntityTicker<BeaconBlockEntity> failing = (world, here, state, entity) -> {
            check(context.polymorph$getContext() == machine, "missing context inside failing ticker");
            marker.set(new IllegalArgumentException("intentional recipe test"));
            throw marker.get();
        };
        var ctor = Class.forName(LevelChunk.class.getName() + "$BoundTickingBlockEntity")
            .getDeclaredConstructor(LevelChunk.class, BlockEntity.class, BlockEntityTicker.class);
        ctor.setAccessible(true);
        var ticker = (TickingBlockEntity) ctor.newInstance(level.getChunkAt(pos), machine, failing);
        try {
            ticker.tick();
            throw new AssertionError("expected reported exception, disable removeErroringBlockEntities");
        } catch (ReportedException expected) {
            check(marker.get() != null && expected.getReport().getException() == marker.get(), "wrong reported exception");
        }
        check(context.polymorph$getContext() == null, "failed machine retained");
        System.out.println("PROBE_RECIPE_FAILURE original exception preserved, context cleared");
    }

    private static void checkWorkerScopes(MinecraftServer server) throws Exception {
        var factory = tests.values().stream().filter(t -> t.factory).findFirst().orElseThrow().level;
        check(DimensionTickCoordinator.usesIdleWorker(factory), "factory idle queue unavailable");
        var owner = Thread.currentThread();
        DimensionTickCoordinator.onIdleLevel(server.overworld(), () -> {
            check(Thread.currentThread() == owner, "overworld dispatched to worker");
            check(DimensionTickCoordinator.getCurrentDimension() == server.overworld(), "owner scope");
            check(!DimensionTickCoordinator.isParallelThread(), "owner identified as worker");
            return true;
        });
        var expected = new IllegalArgumentException("intentional idle task failure");
        try {
            DimensionTickCoordinator.onIdleLevel(factory, () -> {
                check(DimensionTickCoordinator.getCurrentDimension() == factory, "wrong idle owner");
                check(DimensionTickCoordinator.isParallelThread(), "missing idle worker");
                check(DimensionTickCoordinator.shouldDeferToServerThread(), "idle worker bypassed handoff");
                check(!DimensionTickCoordinator.isSimulatingOnWorker(), "idle request marked as simulation");
                throw expected;
            });
            throw new AssertionError("idle exception swallowed");
        } catch (CompletionException e) {
            check(e.getCause() == expected, "wrong task failure " + e);
        }
        var poolMethod = DimensionTickCoordinator.class.getDeclaredMethod("getPool");
        poolMethod.setAccessible(true);
        var pool = (ThreadPoolExecutor) poolMethod.invoke(null);
        for (int i = 0; i < pool.getMaximumPoolSize() * 2; i++) {
            var clean = pool.submit(() -> !DimensionTickCoordinator.isParallelThread()
                && !DimensionTickCoordinator.shouldDeferToServerThread()
                && !DimensionTickCoordinator.isSimulatingOnWorker()
                && DimensionTickCoordinator.getCurrentDimension() == null);
            check(clean.get(10, TimeUnit.SECONDS), "pool task inherited world ownership");
        }
        check(!DimensionTickCoordinator.isParallelThread() && DimensionTickCoordinator.getCurrentDimension() == null,
            "server inherited world ownership");
        System.out.println("PROBE_SCOPES owner, simulation, idle exception and pool reuse verified");
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        var test = tests.get(level);
        if (test == null || test.phase >= END || failure.get() != null) {
            return;
        }
        // A separate disposable run checks the real MinecraftServer.stopServer
        // path after a failed independent level tick. Never catch this marker.
        if (test.phase == 150 && test.factory && Boolean.getBoolean("probe.failedStop")
                && IndependentFactories.independentWorker() && fault.compareAndSet(false, true)) {
            System.out.println("PROBE_STOP_FAULT independent worker");
            throw new IllegalStateException("PROBE_EXPECTED_STOP_FAILURE");
        }
        try {
            test.step();
        } catch (Throwable err) {
            failure.compareAndSet(null, err);
        }
    }

    private TickingBlockEntity wrapperAtPos() throws ReflectiveOperationException {
        var field = LevelChunk.class.getDeclaredField("tickersInLevel");
        field.setAccessible(true);
        return (TickingBlockEntity) ((Map<?, ?>) field.get(level.getChunkAt(POS))).get(POS);
    }

    private void populate() throws ReflectiveOperationException {
        // Real bindings and sentinels share the same list during additions and removals.
        for (int i = 0; i < 1152; i++) {
            var p = new BlockPos(1 + i % 12, 90 + i / 144, 1 + (i / 12) % 12);
            level.setBlock(p, Blocks.BEACON.defaultBlockState(), 18);
        }
        level.setBlockAndUpdate(HOPPER.below(), Blocks.BARREL.defaultBlockState());
        level.setBlockAndUpdate(HOPPER, Blocks.HOPPER.defaultBlockState());
        level.setBlockAndUpdate(POS, Blocks.BEACON.defaultBlockState());
        wrapper = wrapperAtPos();
        check(wrapper.getPos().equals(POS) && !wrapper.isRemoved(), "fresh wrapper");
        if (Boolean.getBoolean("probe.verifyRemoval")) {
            var original = level.getBlockEntity(POS);
            var cached = wrapper.getClass().getDeclaredField("dimparallel_factory$originalMachine");
            cached.setAccessible(true);
            check(original != null && cached.get(wrapper) == original, "not using the direct removal check");
            original.setRemoved();
            check(wrapper.isRemoved(), "direct removal");
            original.clearRemoved();
            check(!wrapper.isRemoved(), "direct recovery");
            // A mod may replace the delegate without going through rebind().
            var field = wrapper.getClass().getDeclaredField("ticker");
            field.setAccessible(true);
            Object previous = field.get(wrapper);
            try {
                field.set(wrapper, new TickingBlockEntity() {
                    public void tick() { throw new AssertionError("unexpected tick"); }
                    public boolean isRemoved() { return true; }
                    public BlockPos getPos() { return POS; }
                    public String getType() { return "replacement"; }
                });
                check(wrapper.isRemoved(), "foreign ticker ignored");
            } finally {
                field.set(wrapper, previous);
            }
            check(!wrapper.isRemoved(), "direct restore");
        }
        for (int i = 0; i < SIZE; i++) {
            level.addBlockEntityTicker(new Sentinel(i));
        }
    }

    public static void observeRecipe(Level level, BeaconBlockEntity beacon) {
        if (!RECIPES) {
            return;
        }
        var test = tests.get(level);
        if (test == null || test.phase < START || test.phase >= END) {
            return;
        }
        test.observations++;
        if (((IRecipeContext) level.getRecipeManager()).polymorph$getContext() != beacon) {
            test.wrongContext++;
            if (test.observations <= 100_000) {
                test.matchedSampleErrors++;
            }
        }
    }

    private void step() throws ReflectiveOperationException {
        phase++;
        independent |= IndependentFactories.independentWorker();
        if (phase < START) {
            return;
        }
        if (factory) {
            check(DimensionTickCoordinator.getCurrentDimension() == level, "wrong thread owner");
        }
        if (IndependentFactories.independentWorker()) {
            check(DimensionTickCoordinator.isParallelThread(), "worker not recognised");
            check(DimensionTickCoordinator.shouldDeferToServerThread(), "missing handoff");
            check(DimensionTickCoordinator.isSimulatingOnWorker(), "simulation not recognised");
        } else if (!factory) {
            check(!DimensionTickCoordinator.isParallelThread(), "overworld marked as worker");
        }
        if (phase == START) {
            populate();
            return;
        }
        check(seen == SIZE, "order " + seen + " at " + phase);
        seen = 0;
        if (phase == 14) {
            var beacon = new BeaconBlockEntity(POS, Blocks.BEACON.defaultBlockState());
            level.getChunkAt(POS).addAndRegisterBlockEntity(beacon);
            check(wrapper == wrapperAtPos() && wrapper.getPos().equals(POS) && !wrapper.isRemoved(), "rebind");
            if (Boolean.getBoolean("probe.verifyRemoval")) {
                var cached = wrapper.getClass().getDeclaredField("dimparallel_factory$originalMachine");
                var binding = wrapper.getClass().getDeclaredField("dimparallel_factory$originalTicker");
                cached.setAccessible(true);
                binding.setAccessible(true);
                check(cached.get(wrapper) == null && binding.get(wrapper) == null, "rebind retained old machine");
                System.out.println("PROBE_REMOVAL_PASS " + level.dimension().location());
            }
            beacon.setRemoved();
            check(wrapper.isRemoved(), "setRemoved");
            beacon.clearRemoved();
            check(!wrapper.isRemoved(), "clearRemoved");
        }
        if (phase == 16 || (phase > 17 && phase < 140)) {
            if (phase != 16 && phase % 2 == 0) {
                level.setBlockAndUpdate(POS, Blocks.BEACON.defaultBlockState());
                wrapper = wrapperAtPos();
                check(wrapper.getPos().equals(POS) && !wrapper.isRemoved(), "replacement");
            } else {
                level.setBlockAndUpdate(POS, Blocks.AIR.defaultBlockState());
                check(wrapper.isRemoved(), "stale wrapper after removal");
            }
        }
        if (phase == 40 || phase == 115) {
            var hopper = (HopperBlockEntity) level.getBlockEntity(HOPPER);
            hopper.setItem(0, new ItemStack(Items.COPPER_INGOT, 3));
            hopper.setChanged();
        }
        if (phase == 100 || phase == END) {
            var out = (BarrelBlockEntity) level.getBlockEntity(HOPPER.below());
            int count = out.getItem(0).getCount();
            check(count == (phase == 100 ? 3 : 6), "hopper wake " + count);
        }
        if (phase == END) {
            int rounds = END - START;
            check(reads == calls && calls == SIZE * rounds, "position or call count");
            check(checks == calls + rounds - 1, "checks " + checks);
            check(!factory || independent, "factory did not run independently");
            System.out.println("PROBE_WORLD " + level.dimension().location() + " rounds=" + rounds
                + " checks=" + checks + " calls=" + calls + " independent=" + independent
                + " observations=" + observations + " wrong=" + wrongContext);
            done.incrementAndGet();
        }
    }

    private final class Sentinel implements TickingBlockEntity {
        private final int id;

        Sentinel(int id) {
            this.id = id;
        }

        @Override
        public boolean isRemoved() {
            if (phase >= END || failure.get() != null) {
                return true;
            }
            checks++;
            if (id >= 0 && seen != id) {
                throw new AssertionError("early removal probe " + id + " at " + seen);
            }
            return id < 0;
        }

        @Override
        public BlockPos getPos() {
            check(seen == id, "early position probe");
            reads++;
            return POS;
        }

        @Override
        public String getType() {
            return "probe:order";
        }

        @Override
        public void tick() {
            check(id == seen++, "order changed");
            if (id == 0) {
                level.addBlockEntityTicker(new Sentinel(-1));
            }
            calls++;
        }
    }
}
