package cn.disy920.dimparallel_factory.factory;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FactoryPressureTest {
    @Test
    void allocationsAreStableCappedAndIndependent(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("world.dat");
        var service = FactoryService.open(file);
        UUID owner = UUID.randomUUID(), guest = UUID.randomUUID();
        String first = service.ensureOwned(owner);
        service.rename(first, owner, "黄铜厂");
        service.setPermission(first, owner, guest, "admin", true);
        String second = service.unlockForPressure(first, id -> id.endsWith("_2")).orElseThrow();
        assertFalse(second.endsWith("_2"));
        String third = service.unlockForPressure(second, ignored -> false).orElseThrow();
        assertTrue(service.unlockForPressure(first, ignored -> false).isEmpty());
        var reopened = FactoryService.open(file);
        assertEquals(List.of(first, second, third), reopened.ownedFactories(owner));
        assertEquals(first, reopened.ensureOwned(owner));
        assertEquals(2, reopened.slot(second));
        assertEquals("黄铜厂", reopened.suffix(first));
        assertFalse(reopened.canManage(second, guest));
        assertEquals(first, reopened.noticeFrom(second));
        assertEquals(second, reopened.noticeFrom(third));
        reopened.clearNotices(List.of(second, third));
        assertEquals("", FactoryService.open(file).noticeFrom(third));
    }

    @Test
    void previousSaveBecomesFirstSlot() {
        var legacy = new FactoryRegistry();
        UUID owner = UUID.randomUUID();
        legacy.register("test:original", owner);
        var data = legacy.write();
        data.putInt("version", 2);
        data.getList("factories", Tag.TAG_COMPOUND).getCompound(0).remove("slot");
        var restored = FactoryRegistry.read(data);
        restored.unlock("test:second", "test:original");
        assertEquals(List.of("test:original", "test:second"), restored.ownedFactories(owner));
    }

    @Test
    void manualAndAutomaticGrantsShareSlotsAndRejectStaleClicks(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("factories.dat");
        var service = FactoryService.open(file);
        UUID owner = UUID.randomUUID();
        String first = service.addForPlayer(owner, 0, id -> false);
        assertEquals(first, service.ensureOwned(owner));
        assertThrows(IllegalStateException.class, () -> service.addForPlayer(owner, 0, id -> false));
        String second = service.unlockForPressure(first, id -> false).orElseThrow();
        assertThrows(IllegalStateException.class, () -> service.addForPlayer(owner, 1, id -> false));
        String third = service.addForPlayer(owner, 2, id -> id.endsWith("_3"));
        assertFalse(third.endsWith("_3"));
        assertThrows(IllegalStateException.class, () -> service.addForPlayer(owner, 3, id -> false));
        assertTrue(service.unlockForPressure(first, id -> false).isEmpty());
        var reopened = FactoryService.open(file);
        assertEquals(List.of(first, second, third), reopened.ownedFactories(owner));
        assertEquals("", reopened.noticeFrom(third));
        assertEquals("工厂维度3", reopened.suffix(third));
    }
}
