package cn.disy920.dimparallel_factory.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class DropCaptureMapTest {
    @Test
    void nestedUseRestoresOuterCapture() {
        var drops = new DropCaptureMap<Integer, String>();
        drops.put(1, "outer");
        drops.put(2, "other");
        drops.put(1, "inner");
        assertEquals("inner", drops.get(1));
        assertEquals("other", drops.get(2));
        assertEquals(2, drops.size());
        assertEquals("inner", drops.remove(1));
        assertEquals("outer", drops.get(1));
        drops.remove(2);
        drops.remove(1);
        assertTrue(drops.isEmpty());
    }

    @Test
    void workerReuseDoesNotExposeAnotherWorldAtTheSamePosition() throws Exception {
        var drops = new DropCaptureMap<Integer, String>();
        drops.put(1, "world A");
        try (var pool = Executors.newSingleThreadExecutor()) {
            pool.submit(() -> {
                assertNull(drops.get(1));
                drops.put(1, "world B");
                assertEquals("world B", drops.remove(1));
            }).get(5, TimeUnit.SECONDS);
            assertTrue(pool.submit(drops::isEmpty).get(5, TimeUnit.SECONDS));
        }
        assertEquals("world A", drops.remove(1));
    }

    @Test
    void unassignedRailwayIdIsAMiss() {
        var index = new ConcurrentLookupMap<Integer, String>();
        index.put(1, "node");
        assertNull(index.get(null));
        assertNull(index.remove(null));
        assertFalse(index.containsKey(null));
        assertEquals("node", index.get(1));
    }
}
