package cn.disy920.dimparallel_factory.core;

import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/** Collision callbacks may change the stepping world from a native worker thread. */
public final class SableStepChanges {
    /** Also covers the pipeline's Java work before and after the narrower native callback window. */
    public interface Pipeline {
        boolean dimparallel_factory$inPhysicsTick();
    }

    private static final class Step {
        final ArrayDeque<Runnable> changes = new ArrayDeque<>();
        // Only accessed by CBC's serialized contact callback. Discarded even if the native call fails.
        IdentityHashMap<BlockEntity, ItemStack> fuzes;
    }

    private record WorldEffect(ServerLevel level, Runnable action) {
        void apply(MinecraftServer server) {
            if (server.getLevel(level.dimension()) == level) {
                action.run();
            }
        }
    }

    private static final ConcurrentHashMap<ServerLevel, Step> active = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<MinecraftServer, ArrayDeque<WorldEffect>> worldEffects = new ConcurrentHashMap<>();

    private SableStepChanges() {}

    public static void step(ServerLevel level, Runnable nativeStep) {
        var step = new Step();
        if (active.putIfAbsent(level, step) != null) {
            throw new IllegalStateException("Overlapping Sable physics steps in " + level.dimension().location());
        }
        try {
            nativeStep.run();
        } finally {
            active.remove(level, step);
        }
        // The native call and its callbacks have returned. No native monitor is held during replay.
        step.changes.forEach(Runnable::run);
    }

    public static boolean isStepping(ServerLevel level) {
        return active.containsKey(level);
    }

    public static LevelChunk loadedChunk(ServerLevel level, BlockPos pos) {
        return ((LoadedChunkAccess)level.getChunkSource()).dimparallel_factory$loadedChunk(pos.getX() >> 4, pos.getZ() >> 4);
    }

    /** Never create a block entity or request a chunk from a waiting physics callback. */
    public static BlockEntity loadedEntity(ServerLevel level, BlockPos pos) {
        var chunk = loadedChunk(level, pos);
        var entity = chunk == null ? null : chunk.getBlockEntities().get(pos);
        return entity == null || entity.isRemoved() ? null : entity;
    }

    public static ItemStack pendingFuze(BlockEntity shell) {
        var step = shell.getLevel() instanceof ServerLevel level ? active.get(level) : null;
        return step == null || step.fuzes == null ? null : step.fuzes.get(shell);
    }

    /** Later contacts must see earlier durability changes before the owner can update the entity. */
    public static boolean deferFuze(BlockEntity shell, ItemStack fuze, Runnable write) {
        if (!(shell.getLevel() instanceof ServerLevel level)) {
            return false;
        }
        return active.computeIfPresent(level, (key, step) -> {
            if (step.fuzes == null) {
                step.fuzes = new IdentityHashMap<>();
            }
            step.fuzes.put(shell, fuze);
            step.changes.add(() -> {
                if (loadedEntity(level, shell.getBlockPos()) == shell) {
                    write.run();
                }
            });
            return step;
        }) != null;
    }

    public static boolean enqueueWorldEffect(ServerLevel level, Runnable effect) {
        return enqueue(level, () -> {
            var server = level.getServer();
            // Publish the effect atomically with respect to a save detaching this server's queue.
            IndependentFactories.publishForPost(() -> worldEffects.compute(server, (key, queue) -> {
                var effects = queue == null ? new ArrayDeque<WorldEffect>() : queue;
                effects.add(new WorldEffect(level, effect));
                return effects;
            }));
        });
    }

    /** A factory can return to a foreground tick before the next Post event. Leave other worlds queued. */
    static void finishBeforeResuming(ServerLevel level) {
        var server = level.getServer();
        if (!worldEffects.containsKey(server)) {
            return;
        }
        var ready = new ArrayDeque<WorldEffect>();
        worldEffects.computeIfPresent(server, (key, queue) -> {
            queue.removeIf(effect -> {
                if (effect.level != level) {
                    return false;
                }
                ready.add(effect);
                return true;
            });
            return queue.isEmpty() ? null : queue;
        });
        // Effects may themselves post work or request a save. Never run them under the map lock.
        ready.forEach(effect -> effect.apply(server));
    }

    static boolean hasWorldEffects(MinecraftServer server) {
        return worldEffects.containsKey(server);
    }

    /** Called on the server thread for completed steps, before automatic factory unload. */
    public static void finishWorldEffects(MinecraftServer server) {
        var effects = worldEffects.remove(server);
        if (effects != null) {
            effects.forEach(effect -> effect.apply(server));
        }
    }

    public static void forgetServer(MinecraftServer server) {
        worldEffects.remove(server);
    }

    public static boolean enqueue(ServerLevel level, Runnable update) {
        return active.computeIfPresent(level, (key, step) -> {
            step.changes.add(update);
            return step;
        }) != null;
    }
}
