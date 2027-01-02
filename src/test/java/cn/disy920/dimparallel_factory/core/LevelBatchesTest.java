package cn.disy920.dimparallel_factory.core;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;

class LevelBatchesTest {
    @Test void templateLoadsRestoreTheOuterOperation() {
        assertNull(PatternLoad.current());
        PatternLoad.during(() -> {
            var outer = PatternLoad.current();
            assertNotNull(outer);
            assertThrows(IllegalStateException.class, () -> PatternLoad.during(() -> {
                assertNotSame(outer, PatternLoad.current());
                throw new IllegalStateException();
            }));
            assertSame(outer, PatternLoad.current());
            return null;
        });
        assertNull(PatternLoad.current());
    }

    @Test void constraintRemovalSkipsReplacementsAndRetainsOrder() {
        var map = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<Integer, String>());
        map.put(3, "old");
        map.put(1, "remove");
        var values = ConcurrentTables.orderedValues(map);
        var replacement = new String("old");
        map.put(3, replacement);
        map.put(2, "new");
        assertEquals(List.of("old", "remove"), List.copyOf(values));
        values.removeIf(v -> {
            assertFalse(Thread.holdsLock(map));
            return true;
        });
        assertSame(replacement, map.get(3));
        assertEquals(List.of(3, 2), List.copyOf(map.keySet()));
    }

    @Test void endTickClearsScratchButKeepsDeferredWork() {
        var level = new LevelBatches();
        level.updatingRelay = true;
        level.fermentationOffset = 4;
        level.railwayFlags.navigationCallDepth = 2;
        level.railwayFlags.trackEdgeCarriageTravelling = true;
        level.firstChunk = new java.util.HashSet<>();
        level.spawnCounts = new it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap<>();
        level.pending().add("next");
        level.endTick();
        assertFalse(level.updatingRelay);
        assertEquals(Integer.valueOf(4), level.fermentationOffset);
        assertEquals(0, level.railwayFlags.navigationCallDepth);
        assertFalse(level.railwayFlags.trackEdgeCarriageTravelling);
        assertNull(level.firstChunk);
        assertNull(level.spawnCounts);
        assertEquals(List.of("next"), level.takePending());
    }

    @Test void assemblyDoesNotLeakAcrossWorkersOrThrowingCallbacks() {
        Object source = new Object(), target = new Object(), other = new Object();
        assertThrows(IllegalStateException.class, () -> AssemblyScope.move(source, target, () -> {
            assertTrue(AssemblyScope.contains(source));
            assertTrue(AssemblyScope.contains(target));
            assertFalse(AssemblyScope.contains(other));
            assertFalse(CompletableFuture.supplyAsync(() -> AssemblyScope.contains(source)).join());
            AssemblyScope.move(target, other, () -> {
                assertTrue(AssemblyScope.contains(source));
                assertTrue(AssemblyScope.contains(other));
            });
            assertFalse(AssemblyScope.contains(other));
            throw new IllegalStateException();
        }));
        assertFalse(AssemblyScope.contains(source));
        assertFalse(AssemblyScope.contains(target));
    }

    @Test void recipeLookupPreservesNegativeHitsAndSurvivesEviction() {
        var table = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<>(16, 0.75f, true));
        assertNull(ConcurrentTables.recipeEntry(table, "key"));
        table.put("key", null);
        assertArrayEquals(new Object[] {null}, ConcurrentTables.recipeEntry(table, "key"));
        table.put("key", "result");
        Object[] snapshot = ConcurrentTables.recipeEntry(table, "key");
        table.clear();
        assertArrayEquals(new Object[] {"result"}, snapshot);
    }

    @Test void queuesFollowLevelsAcrossWorkers() throws Exception {
        LevelBatches[] levels = { new LevelBatches(), new LevelBatches() };
        try (var a = Executors.newSingleThreadExecutor(); var b = Executors.newSingleThreadExecutor()) {
            for (int n = 0; n < 100; n++) {
                var first = a.submit(() -> fill(levels[0], "a"));
                var second = b.submit(() -> fill(levels[1], "b"));
                first.get(5, TimeUnit.SECONDS);
                second.get(5, TimeUnit.SECONDS);
                b.submit(() -> drain(levels[0], "a")).get(5, TimeUnit.SECONDS);
                a.submit(() -> drain(levels[1], "b")).get(5, TimeUnit.SECONDS);
            }
        }
    }

    private void fill(LevelBatches level, String id) {
        level.wheels.add(id);
        level.wheels.add(id);
        level.tracks.add(id);
        level.pending().add(id);
        level.questItems.add(id);
        level.questByItem.put("key", List.of(id));
    }

    private void drain(LevelBatches level, String id) {
        assertEquals(List.of(id), List.copyOf(level.wheels));
        assertEquals(List.of(id), List.copyOf(level.tracks));
        level.wheels.clear();
        level.tracks.clear();
        var old = level.takePending();
        level.pending().add("callback");
        assertEquals(List.of(id), old);
        old.clear();
        assertEquals(List.of("callback"), level.takePending());
        assertEquals(List.of(id), level.questItems);
        assertEquals(List.of(id), level.questByItem.get("key"));
        level.questItems.clear();
        level.questByItem.clear();
    }

    @Test void iterationDuringPublicationAndQueueDrain() throws Exception {
        var map = ConcurrentTables.concurrentMap(new HashMap<Integer,Integer>());
        var queue = ConcurrentTables.monitors(new ConcurrentLinkedQueue<Integer>());
        var list = ConcurrentTables.maids(new ArrayList<Integer>());
        try (var pool = Executors.newFixedThreadPool(8)) {
            List<Future<?>> results = new ArrayList<>();
            for (int n = 0; n < 8; n++) {
                int offset = n * 1000;
                results.add(pool.submit(() -> {
                    for (int j = offset; j < offset + 1000; j++) {
                        map.put(j, j);
                        queue.add(j);
                        if (j % 10 == 0) {
                            list.add(j);
                            map.keySet().forEach(k -> assertEquals(k, map.get(k)));
                            list.forEach(k -> assertTrue(k >= 0));
                        }
                    }
                }));
            }
            for (var result : results) {
                result.get(15, TimeUnit.SECONDS);
            }
        }
        assertEquals(8000, map.size());
        assertEquals(8000, java.util.Set.copyOf(queue).size());
        assertEquals(800, list.size());
    }
}
