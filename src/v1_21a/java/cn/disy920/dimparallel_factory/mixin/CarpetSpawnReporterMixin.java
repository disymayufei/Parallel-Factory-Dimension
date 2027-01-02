package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.LevelBatches;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.HashMap;
import java.util.HashSet;
import net.minecraft.world.entity.MobCategory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "carpet.utils.SpawnReporter", remap = false)
abstract class CarpetSpawnReporterMixin {
    @Shadow public static Object2LongOpenHashMap<MobCategory> local_spawns;
    @Shadow public static HashSet<MobCategory> first_chunk_marker;
    @Shadow @Final public static HashMap<Object, Object> spawn_stats;
    @Shadow @Final public static HashMap<Object, Object> spawned_mobs;

    // Called by Carpet's own handlers after Mixin has merged them into Minecraft.
    @Unique private static Object2LongOpenHashMap<MobCategory> dimparallel_factory$getCounts() {
        var batch = LevelBatches.worker();
        return batch == null ? local_spawns : batch.spawnCounts;
    }

    @Unique private static void dimparallel_factory$setCounts(Object2LongOpenHashMap<MobCategory> counts) {
        var batch = LevelBatches.worker();
        if (batch == null) {
            local_spawns = counts;
        } else {
            batch.spawnCounts = counts;
        }
    }

    @Unique private static HashSet<MobCategory> dimparallel_factory$getFirst() {
        var batch = LevelBatches.worker();
        return batch == null ? first_chunk_marker : batch.firstChunk;
    }

    @Unique private static void dimparallel_factory$setFirst(HashSet<MobCategory> marker) {
        var batch = LevelBatches.worker();
        if (batch == null) {
            first_chunk_marker = marker;
        } else {
            batch.firstChunk = marker;
        }
    }

    // resetSpawnStats initializes just the dimensions present when tracking was started.
    @WrapOperation(method = {"registerSpawn", "getRecentSpawns", "makeTrackingReport"}, require = 4,
        at = @At(value = "INVOKE", target = "Ljava/util/HashMap;get(Ljava/lang/Object;)Ljava/lang/Object;"))
    private static Object dimparallel_factory$ensureDimension(HashMap<?, ?> map, Object key, Operation<Object> original) {
        if (map != spawn_stats && map != spawned_mobs) {
            return original.call(map, key);
        }
        synchronized (map) {
            if (map == spawn_stats) {
                return spawn_stats.computeIfAbsent(key, ignored -> new Object2LongOpenHashMap<>());
            }
            return spawned_mobs.computeIfAbsent(key, ignored -> dimparallel_factory$newRecentQueue());
        }
    }

    @Unique
    private static Object dimparallel_factory$newRecentQueue() {
        try {
            return Class.forName("carpet.utils.EvictingQueue").getConstructor().newInstance();
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Unable to initialize Carpet's per-dimension spawn history", error);
        }
    }
}
