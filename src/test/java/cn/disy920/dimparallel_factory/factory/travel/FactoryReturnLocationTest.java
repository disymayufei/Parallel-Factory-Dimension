package cn.disy920.dimparallel_factory.factory.travel;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FactoryReturnLocationTest {
    @Test
    void visitsAreIsolatedByFactoryAndPlayerAndSurviveSaving() {
        CompoundTag data = new CompoundTag();
        var first = new FactoryReturnLocation("dimparallel_factory:factory/a", 8.25, 65, 10.5, 17, -4);
        var second = new FactoryReturnLocation("dimparallel_factory:factory/b", -20, 75, 4, 100, 5);
        assertTrue(FactoryReturnLocation.lastVisit(data, first.dimension()).isEmpty());
        second.rememberVisit(data);
        first.rememberVisit(data);
        var latest = new FactoryReturnLocation(first.dimension(), 10, 82, -5, -20, 15);
        latest.rememberVisit(data);
        var loaded = data.copy();
        assertEquals(latest, FactoryReturnLocation.lastVisit(loaded, first.dimension()).orElseThrow());
        assertEquals(second, FactoryReturnLocation.lastVisit(loaded, second.dimension()).orElseThrow());
        assertTrue(FactoryReturnLocation.lastVisit(new CompoundTag(), first.dimension()).isEmpty());
    }

    @Test
    void roundTripsCoordinatesAcrossPlayerDataSave() {
        var location = new FactoryReturnLocation("minecraft:the_nether", -12.25, 70.5, 33.75, 120f, -30f);
        CompoundTag saved = location.write();
        assertEquals(location, FactoryReturnLocation.read(saved).orElseThrow());
    }

    @Test
    void rejectsMalformedOrNonfiniteCoordinates() {
        var tag = new FactoryReturnLocation("minecraft:overworld", 1, 64, 2, 0, 0).write();
        tag.putDouble("x", Double.NaN);
        assertTrue(FactoryReturnLocation.read(tag).isEmpty());
        tag.putDouble("x", 1);
        tag.putString("dimension", "invalid dimension!");
        assertTrue(FactoryReturnLocation.read(tag).isEmpty());
        assertTrue(FactoryReturnLocation.read(new CompoundTag()).isEmpty());
    }
}
