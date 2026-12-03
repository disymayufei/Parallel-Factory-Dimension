package cn.disy920.dimparallel_factory.factory.performance;

import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FactoryPressureStreakTest {
    private static final long SECOND = TimeUnit.SECONDS.toNanos(1);
    private static final long HOT = 20_000_001;

    @Test
    void strictThresholdAndOncePerContinuousEpisode() {
        var streak = new FactoryPressureStreak();
        assertFalse(streak.due(1, 0, HOT));
        assertFalse(streak.due(2, 60 * SECOND, HOT));
        assertTrue(streak.due(3, 60 * SECOND + 1, HOT));
        streak.fulfilled();
        assertFalse(streak.due(4, 130 * SECOND, HOT));
        assertFalse(streak.due(5, 131 * SECOND, HOT - 1));
        assertFalse(streak.due(6, 132 * SECOND, HOT));
        assertFalse(streak.due(8, 250 * SECOND, HOT)); // 漏掉一个服务器刻就会打断连续计时。
        assertTrue(streak.due(9, 311 * SECOND, HOT));
    }
}
