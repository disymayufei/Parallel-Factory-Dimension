package cn.disy920.dimparallel_factory.core;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CompatibilityPolicyTest {
    @Test
    void c2meThreadingGuardAlwaysDisablesParallelTicking() {
        assertFalse(CompatibilityPolicy.allowParallelTicking(true, true));
        assertFalse(CompatibilityPolicy.allowParallelTicking(false, true));
        assertFalse(CompatibilityPolicy.allowParallelTicking(false, false));
        assertTrue(CompatibilityPolicy.allowParallelTicking(true, false));
    }
}
