package cn.disy920.dimparallel_factory.factory;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FactoryTerrainTest {
    @Test
    void areaIsExactly256BlocksAndChunkAligned() {
        assertTrue(FactoryTerrain.containsChunk(-8, -8));
        assertTrue(FactoryTerrain.containsChunk(7, 7));
        assertFalse(FactoryTerrain.containsChunk(-9, 0));
        assertFalse(FactoryTerrain.containsChunk(8, 0));
        assertFalse(FactoryTerrain.containsChunk(0, -9));
        assertFalse(FactoryTerrain.containsChunk(0, 8));
        assertTrue(FactoryTerrain.containsBlock(-128, -128));
        assertTrue(FactoryTerrain.containsBlock(127, 127));
        assertFalse(FactoryTerrain.containsBlock(128, 0));
    }
}
