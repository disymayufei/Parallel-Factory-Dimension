package cn.disy920.dimparallel_factory.core;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MiningScopeTest {
    @Test
    void captureIsLocalToLevelAndCall() throws Exception {
        Object a = new Object();
        Object b = new Object();
        var previous = MiningScope.enter(a);
        try {
            var outer = MiningScope.current(null);
            outer.isBreakingBlock = true;
            assertTrue(MiningScope.collects(null, a));
            assertFalse(MiningScope.collects(null, b));
            try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
                assertFalse(pool.submit(() -> MiningScope.collects(null, a)).get());
            }
            var nested = MiningScope.enter(a);
            try {
                assertSame(outer, MiningScope.current(null));
            } finally {
                MiningScope.leave(nested);
            }
            outer.isBreakingBlock = false;
            var next = MiningScope.enter(b);
            try {
                assertNotSame(outer, MiningScope.current(null));
            } finally {
                MiningScope.leave(next);
            }
            assertSame(outer, MiningScope.current(null));
        } finally {
            MiningScope.leave(previous);
        }
        assertNull(MiningScope.current(null));
    }
}
