package cn.disy920.dimparallel_factory.core;

import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.damagesource.DamageSource;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Owned by the level, including when the worker changes between two ticks. */
public final class LevelBatches {
    public interface Owner {
        LevelBatches dimparallel_factory$batches();
    }

    public final Set<Object> wheels = new ObjectOpenHashSet<>();
    public final Set<Object> tracks = new ObjectOpenHashSet<>();
    public final List<Object> questItems = new ArrayList<>();
    public final Map<Object, List<Object>> questByItem = new HashMap<>();
    public Object2LongOpenHashMap<MobCategory> spawnCounts;
    public HashSet<MobCategory> firstChunk;
    public boolean updatingRelay;
    public DamageSource attack;
    // Bakeries refreshes this on an in-game day boundary. It must outlive the worker tick.
    public volatile Integer fermentationOffset;
    // Updated by the owning worker, read by the server only after that tick's join.
    final DimensionTickCost tickCost = new DimensionTickCost();
    public final RailwayFlags railwayFlags = new RailwayFlags();
    public final java.util.concurrent.atomic.AtomicReference<String> pendingCreator = new java.util.concurrent.atomic.AtomicReference<>();
    private List<Object> pending = new ArrayList<>();

    public static LevelBatches worker() {
        if (DimensionTickCoordinator.isParallelThread()
                && DimensionTickCoordinator.getCurrentDimension() instanceof Owner owner) {
            return owner.dimparallel_factory$batches();
        }
        return null;
    }

    public void endTick() {
        railwayFlags.clear();
        firstChunk = null;
        spawnCounts = null;
        attack = null;
        updatingRelay = false;
    }

    public List<Object> pending() {
        return pending;
    }

    // Initialization callbacks may schedule a new crystal for the next tick.
    public List<Object> takePending() {
        List<Object> batch = pending;
        if (!batch.isEmpty()) {
            pending = new ArrayList<>();
        }
        return batch;
    }
}
