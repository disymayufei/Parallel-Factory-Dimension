package cn.disy920.dimparallel_factory.factory;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FactoryBoundaryTest {
    @Test
    void detectsTransitionsAcrossTheFactoryFootprint() {
        assertTrue(FactoryBoundary.crosses(127, 0, 128, 0));
        assertTrue(FactoryBoundary.crosses(-129, 0, -128, 0));
        assertTrue(FactoryBoundary.crosses(0, 127, 0, 128));
        assertTrue(FactoryBoundary.crosses(0, -129, 0, -128));
        assertFalse(FactoryBoundary.crosses(0, 0, 1, 0));
        assertFalse(FactoryBoundary.crosses(128, 0, 129, 0));
    }

    @Test
    void incomingMeansOutsideToInside() {
        assertTrue(FactoryBoundary.incoming(128, 0, 127, 0));
        assertFalse(FactoryBoundary.incoming(127, 0, 128, 0));
        assertFalse(FactoryBoundary.incoming(0, 0, 1, 0));
    }
}
