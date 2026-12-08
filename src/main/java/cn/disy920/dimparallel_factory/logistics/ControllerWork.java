package cn.disy920.dimparallel_factory.logistics;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntSupplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

/** A controller's local tick owns these fields until the dimension workers join. */
public final class ControllerWork {
    private static final ThreadLocal<ControllerWork> CURRENT = new ThreadLocal<>();
    private record Action(Object component, Runnable run) {}
    private record Demand(UUID network, UUID gauge) {}

    private final BlockEntity controller;
    private final Map<?, ?> components;
    private final Map<Demand, Integer> externalDemand = new HashMap<>();
    private List<Action> pending;
    private long nextSample = Long.MIN_VALUE;
    private boolean sampling;

    public ControllerWork(BlockEntity controller, Map<?, ?> components) {
        this.controller = controller;
        this.components = components;
    }

    public static ControllerWork current() {
        return CURRENT.get();
    }

    public boolean sampling() {
        return sampling;
    }

    public void tick(ServerLevel level, Runnable tick) {
        long now = level.getGameTime();
        sampling = now >= nextSample;
        if (sampling) {
            nextSample = now + 10;
        }
        ControllerWork previous = CURRENT.get();
        CURRENT.set(this);
        try {
            tick.run();
            if (pending != null) {
                var batch = pending;
                DimensionTickCoordinator.deferToServerThread(() -> replay(level, batch));
            }
        } finally {
            pending = null;
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    public void enqueue(Object component, Runnable action) {
        if (pending == null) {
            pending = new ArrayList<>();
        }
        pending.add(new Action(component, action));
    }

    public int externalDemand(UUID network, UUID gauge, IntSupplier read) {
        var key = new Demand(network, gauge);
        if (sampling) {
            enqueue(null, () -> externalDemand.put(key, read.getAsInt()));
        }
        return externalDemand.getOrDefault(key, 0);
    }

    public static boolean installed(ServerLevel level, BlockEntity controller) {
        var pos = controller.getBlockPos();
        return !controller.isRemoved() && level.getServer().getLevel(level.dimension()) == level
            && level.hasChunkAt(pos) && level.getBlockEntity(pos) == controller;
    }

    private void replay(ServerLevel level, List<Action> batch) {
        if (!installed(level, controller)) {
            return;
        }
        var installed = Collections.newSetFromMap(new IdentityHashMap<>());
        installed.addAll(components.values());
        if (sampling) {
            externalDemand.clear();
        }
        for (var action : batch) {
            if (action.component == null || installed.contains(action.component)) {
                action.run.run();
            }
        }
    }
}
