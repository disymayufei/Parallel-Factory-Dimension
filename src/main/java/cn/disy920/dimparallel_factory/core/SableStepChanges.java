package cn.disy920.dimparallel_factory.core;

import java.util.ArrayDeque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/** Collision callbacks may change the stepping world from a native worker thread. */
public final class SableStepChanges {
    private static final ConcurrentHashMap<ServerLevel, ArrayDeque<Runnable>> active = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<MinecraftServer, ConcurrentLinkedQueue<Runnable>> worldEffects = new ConcurrentHashMap<>();

    private SableStepChanges() {}

    public static void step(ServerLevel level, Runnable nativeStep) {
        var changes = new ArrayDeque<Runnable>();
        if (active.putIfAbsent(level, changes) != null) {
            throw new IllegalStateException("Overlapping Sable physics steps in " + level.dimension().location());
        }
        try {
            nativeStep.run();
        } finally {
            active.remove(level, changes);
        }
        // The native call and its callbacks have returned. No native monitor is held during replay.
        changes.forEach(Runnable::run);
    }

    public static boolean isStepping(ServerLevel level) {
        return active.containsKey(level);
    }

    public static boolean enqueueWorldEffect(ServerLevel level, Runnable effect) {
        return enqueue(level, () -> {
            var server = level.getServer();
            worldEffects.computeIfAbsent(server, key -> new ConcurrentLinkedQueue<>()).add(() -> {
                if (server.getLevel(level.dimension()) == level) {
                    effect.run();
                }
            });
        });
    }

    /** Called on the server thread after all level ticks, before automatic factory unload. */
    public static void finishWorldEffects(MinecraftServer server) {
        var effects = worldEffects.remove(server);
        if (effects != null) {
            effects.forEach(Runnable::run);
        }
    }

    public static void forgetServer(MinecraftServer server) {
        worldEffects.remove(server);
    }

    public static boolean enqueue(ServerLevel level, Runnable update) {
        return active.computeIfPresent(level, (key, changes) -> {
            changes.add(update);
            return changes;
        }) != null;
    }
}
