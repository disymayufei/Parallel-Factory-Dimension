package cn.disy920.dimparallel_factory.core;

import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;

/** 只在读取方块或流体状态所需的区块调用内借用占位区块。 */
public final class WorkerChunkReads {
    private static final ThreadLocal<WorkerChunkReads> LOCAL = new ThreadLocal<>();
    private static final int CAPACITY = 4;
    private Level readingLevel;
    private long readingPosition;
    private EmptyLevelChunk[] entries;
    private int next;

    private WorkerChunkReads() {}

    public static LevelChunk read(Level level, int x, int z, Supplier<LevelChunk> lookup) {
        var scope = LOCAL.get();
        if (scope == null) {
            scope = new WorkerChunkReads();
            LOCAL.set(scope);
        }
        var previousLevel = scope.readingLevel;
        long previousPosition = scope.readingPosition;
        scope.readingLevel = level;
        scope.readingPosition = ChunkPos.asLong(x, z);
        try {
            return lookup.get();
        } finally {
            scope.readingLevel = previousLevel;
            scope.readingPosition = previousPosition;
        }
    }

    public static LevelChunk empty(Level level, int x, int z) {
        var scope = LOCAL.get();
        if (scope == null || scope.readingLevel != level || scope.readingPosition != ChunkPos.asLong(x, z)) {
            return create(level, x, z);
        }
        if (scope.entries == null) {
            scope.entries = new EmptyLevelChunk[CAPACITY];
        }
        for (var entry : scope.entries) {
            if (entry != null && entry.getLevel() == level && entry.getPos().x == x && entry.getPos().z == z) {
                return entry;
            }
        }
        var chunk = create(level, x, z);
        scope.entries[scope.next] = chunk;
        scope.next = (scope.next + 1) % CAPACITY;
        return chunk;
    }

    private static EmptyLevelChunk create(Level level, int x, int z) {
        var biome = level.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS);
        return new EmptyLevelChunk(level, new ChunkPos(x, z), biome);
    }

    static void finishTick() {
        LOCAL.remove();
    }
}
