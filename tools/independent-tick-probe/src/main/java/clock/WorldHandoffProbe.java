package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.core.SableStepChanges;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;

/** Eight concurrent producers and a single world owner, including repeated transitions to empty. */
final class WorldHandoffProbe {
    private static final int WRITERS = 8, ROUNDS = 512, BURST = 8;
    private static ServerLevel target;
    private static SaveMarker marker;
    private static boolean failNextSave;
    private static final class SaveFailure extends RuntimeException {}

    private static final class SaveMarker extends SavedData {
        int revision = 1;
        int snapshots;

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            if (Thread.currentThread() != target.getServer().getRunningThread()
                    || IndependentFactories.busy(target)) throw new AssertionError("unsafe snapshot");
            if (marker == this) checkSaveOwner("snapshot");
            snapshots++;
            tag.putInt("revision", revision);
            return tag;
        }
    }

    static void saving(ServerLevel level) {
        if (marker != null && level == target) {
            checkSaveOwner("level");
            if (failNextSave) {
                failNextSave = false;
                throw new SaveFailure();
            }
            marker.revision = 2;
            marker.setDirty();
        }
    }

    private static void checkSaveOwner(String phase) {
        var read = DimensionTickCoordinator.submitIdleLevel(target, Thread::currentThread);
        if (read.getNow(null) != Thread.currentThread() || IndependentFactories.busy(target)) {
            IndependentFactories.await(read);
            IndependentFactories.acquire(target);
            throw new AssertionError("world dispatched during save: " + phase);
        }
    }

    static void tick(MinecraftServer server) throws Exception {
        if (ticks == 8) target = load(server, FactoryRuntime.require(server).ensureOwned(new UUID(17, 234)));
        if (ticks != 90) return;
        IndependentFactories.acquire(target);
        FactoryPhysics.assemble(server, target);
        var owner = Thread.currentThread();
        var next = new int[WRITERS];
        var start = new CyclicBarrier(WRITERS + 1);
        var done = new CompletableFuture<?>[WRITERS];
        try (var pool = Executors.newFixedThreadPool(WRITERS)) {
            for (int i = 0; i < WRITERS; i++) {
                int writer = i;
                done[i] = CompletableFuture.runAsync(() -> {
                    for (int round = 0; round < ROUNDS; round++) {
                        try {
                            start.await(5, TimeUnit.SECONDS);
                        } catch (Exception failure) {
                            throw new AssertionError(failure);
                        }
                        for (int slot = 0; slot < BURST; slot++) {
                            int index = round * BURST + slot;
                            DimensionTickCoordinator.deferTo(target, () -> {
                                if (Thread.currentThread() != owner || next[writer]++ != index) {
                                    throw new AssertionError("wrong owner, missing or reordered transfer");
                                }
                            });
                        }
                    }
                }, pool);
            }
            for (int round = 0; round < ROUNDS; round++) {
                start.await(5, TimeUnit.SECONDS);
                DimensionTickCoordinator.drain(target);
            }
            CompletableFuture.allOf(done).get(5, TimeUnit.SECONDS);
        }
        // The last producer can post after the final drain. Also cross both directions at save.
        var chain = new StringBuilder();
        var lateRead = new CompletableFuture<Thread>();
        DimensionTickCoordinator.deferTo(target, () -> {
            chain.append('A');
            DimensionTickCoordinator.deferTo(server.overworld(), () -> {
                chain.append('B');
                DimensionTickCoordinator.deferTo(target, () -> {
                    chain.append('C');
                    SableStepChanges.step(target, () -> SableStepChanges.enqueueWorldEffect(target, () -> {
                        chain.append('D');
                        DimensionTickCoordinator.deferToServerThread(() -> {
                            chain.append('E');
                            DimensionTickCoordinator.deferTo(target, () -> {
                                chain.append('F');
                                DimensionTickCoordinator.submitIdleLevel(target, Thread::currentThread)
                                    .thenAccept(lateRead::complete);
                            });
                        });
                    }));
                });
            });
        });
        IndependentFactories.beforeSave(server);
        if (!chain.toString().equals("ABCDEF")) throw new AssertionError("incomplete save handoff " + chain);
        if (lateRead.getNow(null) != owner || IndependentFactories.busy(target)) {
            throw new AssertionError("save handed world back to worker");
        }
        if (!DimensionTickCoordinator.usesIdleWorker(target)) throw new AssertionError("idle workers not restored");
        marker = new SaveMarker();
        try {
            verifySaves(server);
        } finally {
            marker = null;
            failNextSave = false;
        }
        DimensionTickCoordinator.drain(target);
        for (int count : next) if (count != ROUNDS * BURST) throw new AssertionError("incomplete writer " + count);
        if (!chain.toString().equals("ABCDEF")) throw new AssertionError("duplicate handoff");
        log("HANDOFF PASS writers=" + WRITERS + " deliveries=" + WRITERS * ROUNDS * BURST
            + " chain=" + chain + " saveOwner=true");
        log("DONE");
        server.halt(false);
    }

    private static void verifySaves(MinecraftServer server) throws Exception {
        marker.setDirty();
        target.getChunkSource().getDataStorage().set("clock_probe_marker", marker);
        if (!server.saveEverything(false, true, true)) throw new AssertionError("save failed");
        if (!DimensionTickCoordinator.usesIdleWorker(target)) throw new AssertionError("save guard leaked");
        var file = DimensionType.getStorageFolder(target.dimension(), server.getWorldPath(LevelResource.ROOT))
            .resolve("data/clock_probe_marker.dat");
        int revision = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data").getInt("revision");
        boolean early = cn.disy920.dimparallel_factory.config.DimParallelConfig.overlapChunkWrites
            && cn.disy920.dimparallel_factory.config.DimParallelConfig.overlapFactoryDataWrites;
        if (revision != 2 || marker.snapshots != (early ? 2 : 1)) throw new AssertionError("stale saved data");
        log("SAVE_DATA snapshots=" + marker.snapshots + " diskRevision=" + revision);
        target.save(null, true, false);
        if (!DimensionTickCoordinator.usesIdleWorker(target)) throw new AssertionError("level guard leaked");
        failNextSave = true;
        try {
            server.saveEverything(false, false, true);
            throw new AssertionError("save failure swallowed");
        } catch (SaveFailure expected) {
            if (!DimensionTickCoordinator.usesIdleWorker(target)) throw new AssertionError("failed save guard leaked");
        }
        log("SAVE_OWNER snapshot=true level=true resumed=true failureRestored=true");
    }
}
