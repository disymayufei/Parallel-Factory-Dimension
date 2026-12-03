package cn.disy920.dimparallel_factory.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

class SpacetimeGearOverlayTest {
    @Test
    void rotationContinuesAtTheSameLimitedSpeedAcrossLongWaits() {
        assertEquals(0f, SpacetimeGearOverlay.rotation(0));
        assertEquals(405f, SpacetimeGearOverlay.rotation(1));
        for (double time : new double[]{1, 2, 60, 3600}) {
            float step = SpacetimeGearOverlay.rotation(time + 0.1) - SpacetimeGearOverlay.rotation(time);
            assertEquals(78.5f, (step + 720f) % 720f, 0.001f);
        }
    }
}
