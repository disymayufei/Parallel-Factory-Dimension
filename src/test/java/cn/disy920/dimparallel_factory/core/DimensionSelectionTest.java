package cn.disy920.dimparallel_factory.core;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DimensionSelectionTest {
    @Test
    void discoversDimensionsFromEachCurrentSnapshot() {
        assertEquals(List.of("nether"), DimensionSelection.secondary(List.of("overworld", "nether"), "overworld"));
        assertEquals(List.of("nether", "custom"), DimensionSelection.secondary(List.of("overworld", "nether", "custom"), "overworld"));
        assertEquals(List.of("custom"), DimensionSelection.secondary(List.of("overworld", "custom"), "overworld"));
    }
}
