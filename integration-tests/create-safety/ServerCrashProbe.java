package clock;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.authlib.GameProfile;
import dev.ftb.mods.ftbchunks.data.ChunkTeamDataImpl;
import dev.ftb.mods.ftbchunks.data.ClaimedChunkImpl;
import dev.ftb.mods.ftbchunks.data.ClaimedChunkManagerImpl;
import dev.ftb.mods.ftblibrary.math.ChunkDimPos;
import dev.ftb.mods.ftbteams.api.Team;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Only for a fresh, disposable loopback server with FTB Chunks 2101.1.22. */
@Mod("clock_probe")
@EventBusSubscriber(modid = "clock_probe")
public final class ServerCrashProbe {
    static final boolean OLD = "baseline".equals(System.getProperty("clock.mode"));
    static boolean ran;

    @SubscribeEvent
    public static void test(ServerTickEvent.Post tick) throws Exception {
        if (ran || !"disposable".equals(System.getProperty("clock.probe")) || tick.getServer().getTickCount() < 15) return;
        ran = true;
        try (var pool = Executors.newFixedThreadPool(8)) {
            drops(tick.getServer().overworld(), pool);
            forceLoads(pool);
            if (!OLD) probes(tick.getServer().overworld());
            System.out.println("CRASH19_PASS baseline=" + OLD);
        } finally {
            tick.getServer().halt(false);
        }
    }

    static void probes(ServerLevel level) throws Exception {
        var user = new FakePlayer(level, new GameProfile(new UUID(19, 2), "ProbeViewer"));
        var eyes = Entity.class.getDeclaredMethod("updateFluidOnEyes");
        eyes.setAccessible(true);
        user.setPos(4.5, 80, 4.5);
        var eye = BlockPos.containing(user.getX(), user.getEyeY(), user.getZ());
        level.setBlock(eye, Blocks.WATER.defaultBlockState(), 3);
        eyes.invoke(user);
        if (user.getEyeInFluidType() != NeoForgeMod.WATER_TYPE.value()) throw new AssertionError("loaded water");
        int x = -50731, z = 59327;
        user.setPos(x * 16 + 0.5, 80, z * 16 + 0.5);
        var chunks = level.getChunkSource();
        if (chunks.getChunkNow(x, z) != null) throw new AssertionError("fixture already loaded");
        eyes.invoke(user);
        if (user.getEyeInFluidType() != NeoForgeMod.EMPTY_TYPE.value() || chunks.getChunkNow(x, z) != null)
            throw new AssertionError("eye sample loaded an absent chunk");
        user.setPos(4.5, 80, 4.5);
        eyes.invoke(user);
        if (user.getEyeInFluidType() != NeoForgeMod.WATER_TYPE.value()) throw new AssertionError("no retry");
        var item = new ItemEntity(level, 4.5, 90, 4.5, new ItemStack(Items.DIRT));
        var hook = java.util.Arrays.stream(Entity.class.getDeclaredMethods())
            .filter(m -> m.getName().contains("itemFallRay") && m.getParameterCount() == 3).findFirst().orElseThrow();
        hook.setAccessible(true);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        Operation<BlockHitResult> clip = args -> {
            calls.incrementAndGet();
            return BlockHitResult.miss(Vec3.ZERO, Direction.DOWN, BlockPos.ZERO);
        };
        for (var start : List.of(new Vec3(4.5, 90, 4.5), new Vec3(x * 16 + 0.5, 90, z * 16 + 0.5))) {
            var ray = new ClipContext(start, start.add(1, -3, 1), ClipContext.Block.FALLDAMAGE_RESETTING, ClipContext.Fluid.WATER, item);
            hook.invoke(item, level, ray, clip);
            hook.invoke(user, level, ray, clip);
        }
        if (calls.get() != 3 || chunks.getChunkNow(x, z) != null) throw new AssertionError("item ray");
        System.out.println("CRASH19_PROBES eye=loaded,absent,retry item=loaded,absent playerRay=unchanged");
    }

    static void drops(ServerLevel world, ExecutorService pool) throws Exception {
        var begin = Block.class.getDeclaredMethod("beginCapturingDrops");
        var stop = Block.class.getDeclaredMethod("stopCapturingDrops");
        begin.setAccessible(true);
        stop.setAccessible(true);
        // Interleave the real NeoForge methods. No world access from foreign threads.
        begin.invoke(null);
        boolean worker = pool.submit(() -> {
            begin.invoke(null);
            return stop.invoke(null) != null;
        }).get(5, TimeUnit.SECONDS);
        boolean lost = stop.invoke(null) == null;
        System.out.println("CRASH19_DROPS lost=" + lost);
        if (!worker || lost != OLD) throw new AssertionError("overlapping captures");
        if (OLD) return;
        var barrier = new CyclicBarrier(8);
        var futures = new ArrayList<Future<?>>();
        for (int i = 0; i < 8; i++) {
            futures.add(pool.submit(() -> {
                for (int j = 0; j < 1000; j++) {
                    begin.invoke(null);
                    barrier.await(5, TimeUnit.SECONDS);
                    if (stop.invoke(null) == null) throw new AssertionError("lost drops");
                }
                return null;
            }));
        }
        for (var f : futures) f.get(15, TimeUnit.SECONDS);
        var pos = new BlockPos(2, 80, 2);
        world.getChunkAt(pos);
        var state = Blocks.DIRT.defaultBlockState();
        begin.invoke(null);
        Block.popResource(world, pos, new ItemStack(Items.APPLE));
        Block.dropResources(state, world, pos);
        Block.dropResources(state, world, pos, null);
        Block.dropResources(state, world, pos, null, null, ItemStack.EMPTY);
        try {
            Block.dropResources(null, world, pos);
            throw new AssertionError("expected failure");
        } catch (NullPointerException expected) {}
        Block.popResource(world, pos, new ItemStack(Items.CARROT));
        var outer = (List<?>) stop.invoke(null);
        if (outer.size() != 2 || !((ItemEntity)outer.getFirst()).getItem().is(Items.APPLE)
                || !((ItemEntity)outer.getLast()).getItem().is(Items.CARROT)) throw new AssertionError("nesting");
        System.out.println("CRASH19_CAPTURE parallel=8000 overloads=3 nested=pass exception=pass");
    }

    static void forceLoads(ExecutorService pool) throws Exception {
        var manager = ClaimedChunkManagerImpl.getInstance();
        var uuid = new UUID(19, 26);
        var team = (Team) Proxy.newProxyInstance(Team.class.getClassLoader(), new Class<?>[]{Team.class},
            (o, m, args) -> switch (m.getName()) {
                case "getId" -> uuid;
                case "hashCode" -> 19;
                case "toString" -> "test";
                case "equals" -> o == args[0];
                default -> throw new UnsupportedOperationException(m.getName());
            });
        var data = new ChunkTeamDataImpl(manager, Path.of("probe.snbt"), team);
        var entered = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        var first = new AtomicBoolean(true);
        var keys = new ArrayList<ChunkDimPos>();
        for (int i = 0; i < 128; i++) {
            var pos = new ChunkDimPos(Level.OVERWORLD, 7000 + i, 7100);
            keys.add(pos);
            manager.registerClaim(pos, new ClaimedChunkImpl(data, pos) {
                @Override public boolean isActuallyForceLoaded() {
                    if (first.compareAndSet(true, false)) {
                        entered.countDown();
                        try {
                            if (!resume.await(5, TimeUnit.SECONDS)) throw new AssertionError("timeout");
                        } catch (InterruptedException e) {
                            throw new AssertionError(e);
                        }
                    }
                    return true;
                }
            });
        }
        var extra = new ChunkDimPos(Level.NETHER, 7070, 7070);
        var marker = new ClaimedChunkImpl(data, extra);
        manager.clearForceLoadedCache();
        var read = pool.submit(() -> manager.isChunkForceLoaded(keys.getFirst()));
        if (!entered.await(5, TimeUnit.SECONDS)) throw new AssertionError("not traversing claims");
        var second = pool.submit(() -> manager.isChunkForceLoaded(keys.getFirst()));
        var writer = pool.submit(() -> manager.registerClaim(extra, marker));
        try {
            writer.get(300, TimeUnit.MILLISECONDS);
        } catch (TimeoutException waitingForRebuild) {
            if (OLD) throw waitingForRebuild;
        } finally {
            resume.countDown();
        }
        boolean cme = false;
        try {
            if (!read.get(5, TimeUnit.SECONDS)) throw new AssertionError("missing claim");
        } catch (ExecutionException e) {
            if (!(e.getCause() instanceof ConcurrentModificationException)) throw e;
            cme = true;
        }
        writer.get(5, TimeUnit.SECONDS);
        boolean complete = second.get(5, TimeUnit.SECONDS);
        System.out.println("CRASH19_FTB cme=" + cme + " complete=" + complete);
        if (OLD != cme || !OLD && !complete) throw new AssertionError("force cache");
        if (!OLD) {
            var work = new ArrayList<Future<?>>();
            for (int i = 0; i < 7; i++) {
                work.add(pool.submit(() -> {
                    for (int j = 0; j < 12000; j++) {
                        if (!manager.isChunkForceLoaded(keys.get(j % keys.size()))) throw new AssertionError("partial");
                    }
                }));
            }
            work.add(pool.submit(() -> {
                for (int j = 0; j < 2000; j++) {
                    manager.unregisterClaim(extra);
                    manager.clearForceLoadedCache();
                    manager.registerClaim(extra, marker);
                }
            }));
            for (var f : work) f.get(15, TimeUnit.SECONDS);
            var old = manager.getForceLoadedChunks(Level.OVERWORLD);
            for (var pos : keys) manager.unregisterClaim(pos);
            if (manager.isChunkForceLoaded(keys.getFirst()) || old.size() < keys.size()) throw new AssertionError("stale");
            System.out.println("CRASH19_FTB_STRESS queries=84000 changes=4000 invalidations=2000");
        } else {
            for (var pos : keys) manager.unregisterClaim(pos);
        }
        manager.unregisterClaim(extra);
        manager.clearForceLoadedCache();
    }
}
