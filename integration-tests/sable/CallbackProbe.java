package probe;

import cn.disy920.dimparallel_factory.core.SableStepChanges;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.physics.callback.*;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import org.joml.Vector3d;

public final class CallbackProbe {
    private static final boolean hasCreate = net.neoforged.fml.ModList.get().isLoaded("create");
    private static final BlockPos FIRST = new BlockPos(2, 110, 2);
    private static final dev.ryanhcode.sable.physics.callback.FragileBlockCallback[] HITS = {
        FragileBlockCallback.INSTANCE, ExplosiveBlockCallback.INSTANCE, BellBlockCallback.INSTANCE, BeehiveBlockCallback.INSTANCE
    };
    private static final Set<ServerLevel> prepared = ConcurrentHashMap.newKeySet();
    private static final Set<ServerLevel> examined = ConcurrentHashMap.newKeySet();
    private static final ConcurrentMap<ServerLevel, int[]> effects = new ConcurrentHashMap<>();

    static void prepare(ServerLevel level) {
        var blocks = new java.util.ArrayList<>(java.util.List.of(Blocks.MELON, Blocks.TNT, Blocks.BELL, Blocks.BEEHIVE));
        if (hasCreate) {
            blocks.add(BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:peculiar_bell")));
        }
        for (int i = 0; i < blocks.size(); i++) {
            var pos = FIRST.east(i);
            level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(pos, blocks.get(i).defaultBlockState());
        }
        effects.put(level, new int[blocks.size()]);
        prepared.add(level);
    }

    public static void exercise() {
        var system = SubLevelPhysicsSystem.getCurrentlySteppingSystem();
        if (system == null) { return; }
        var level = system.getLevel();
        if (!prepared.contains(level) || !SableStepChanges.isStepping(level) || !examined.add(level)) { return; }
        // A real native step is waiting for this callback. A helper must finish without the class or container monitor.
        var future = new FutureTask<Void>(() -> {
            for (int i = 0; i < HITS.length; i++) {
                var pos = FIRST.east(i);
                var response = HITS[i].sable$onCollision(pos, pos, new Vector3d(1, 0, 0), 50);
                if (response.removeCollision() != (i < 2) || response.tangentMotion().lengthSquared() != 0) {
                    throw new AssertionError("changed native contact response " + i);
                }
            }
            // A second contact cannot prime the same TNT twice.
            HITS[1].sable$onCollision(FIRST.east(), FIRST.east(), new Vector3d(1, 0, 0), 50);
            var absent = new BlockPos(32100, 100, 32000);
            HITS[0].sable$onCollision(absent, absent, new Vector3d(1, 0, 0), 50);
            if (hasCreate) {
                var pos = FIRST.east(4);
                var bell = dev.ryanhcode.sable.neoforge.physics.callback.AbstractBellBlockCallback.INSTANCE;
                var response = bell.sable$onCollision(pos, pos, new Vector3d(1, 0, 0), 50);
                if (response.removeCollision() || response.tangentMotion().lengthSquared() != 0) {
                    throw new AssertionError("changed Create bell response");
                }
                var belt = dev.ryanhcode.sable.neoforge.physics.callback.BeltBlockCallback.INSTANCE;
                if (belt.sable$onCollision(absent, absent, new Vector3d(), 50).tangentMotion().lengthSquared() != 0) {
                    throw new AssertionError("unloaded belt moved the body");
                }
            }
            return null;
        });
        Thread.ofPlatform().daemon().name("rapier-test-callback").start(future);
        try {
            future.get(3, TimeUnit.SECONDS);
        } catch (Exception failure) {
            throw new AssertionError("native callback waited for its owner or failed", failure);
        }
    }

    public static void effect(ServerLevel level, BlockPos pos) {
        if (!prepared.contains(level)) { return; }
        try {
            var outer = Arrays.stream(ServerSubLevelContainer.class.getDeclaredFields())
                .filter(f -> f.getName().contains("sableTickLock")).findFirst().orElseThrow();
            outer.setAccessible(true);
            var bridge = Class.forName("dev.ryanhcode.sable.physics.impl.rapier.Rapier3D");
            if (SableStepChanges.isStepping(level) || Thread.holdsLock(bridge)
                    || ((java.util.concurrent.locks.ReentrantLock)outer.get(null)).isHeldByCurrentThread()
                    || !level.getServer().isSameThread()) {
                throw new AssertionError("world effect requires the server thread after physics " + pos);
            }
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
        if (pos.getY() == FIRST.getY() && pos.getZ() == FIRST.getZ()) {
            effects.get(level)[pos.getX() - FIRST.getX()]++;
        } else {
            RapierProbe.collisions.incrementAndGet();
        }
    }

    static void verify(ServerLevel level) {
        if (!examined.contains(level) || !Arrays.equals(effects.get(level), hasCreate ? new int[]{1, 1, 1, 1, 1} : new int[]{1, 1, 1, 1})
                || level.getBlockState(FIRST).is(Blocks.MELON) || level.getBlockState(FIRST.east()).is(Blocks.TNT)
                || level.hasChunkAt(new BlockPos(32100, 100, 32000))) {
            throw new AssertionError("callback effects or chunk load " + Arrays.toString(effects.get(level)));
        }
    }
}
