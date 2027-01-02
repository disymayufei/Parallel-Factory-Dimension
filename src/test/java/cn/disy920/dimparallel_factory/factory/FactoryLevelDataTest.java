package cn.disy920.dimparallel_factory.factory;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FactoryLevelDataTest {
    private static CompoundTag snapshot(FactoryLevelData.Clock clock) {
        return clock.save(new CompoundTag(), null);
    }

    @Test
    void freshFactoryStartsAtMigrationTimeAndDoesNotFollowAnotherFactory() {
        var slow = FactoryLevelData.Clock.load(new CompoundTag(), 5000);
        var fast = FactoryLevelData.Clock.load(new CompoundTag(), 5000);
        assertTrue(slow.isDirty());
        for (int i = 0; i < 40; i++) {
            fast.advance();
            if (i % 4 == 0) {
                slow.advance();
            }
        }
        assertEquals(5010, snapshot(slow).getLong("GameTime"));
        assertEquals(5040, snapshot(fast).getLong("GameTime"));
    }

    @Test
    void savedTimeWinsOverCurrentOverworldEvenForZeroAndLongRunningWorlds() {
        for (long time : new long[] {0L, 3_000_000_000L}) {
            var saved = snapshot(new FactoryLevelData.Clock(time));
            var restored = FactoryLevelData.Clock.load(saved, time + 10000);
            assertEquals(time, snapshot(restored).getLong("GameTime"));
            restored.setDirty(false);
            restored.advance();
            assertTrue(restored.isDirty());
            assertEquals(time + 1, snapshot(restored).getLong("GameTime"));
            assertEquals(time, saved.getLong("GameTime"));
        }
    }
}
