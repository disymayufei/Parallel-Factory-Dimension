package cn.disy920.dimparallel_factory.factory.permission;

import cn.disy920.dimparallel_factory.factory.FactoryCapacity;
import cn.disy920.dimparallel_factory.factory.FactoryService;
import cn.disy920.dimparallel_factory.factory.console.FactoryConsole;

import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FactoryAdmissionTest {
    @TempDir Path directory;

    @Test
    void regularGearRequiresFactoryAccessEvenWhenTheCreativeGearCouldBypassIt() throws Exception {
        var service = FactoryService.open(directory.resolve("registry.dat"));
        UUID owner = UUID.randomUUID(), traveler = UUID.randomUUID();
        String foreign = service.ensureOwned(owner), own = service.ensureOwned(traveler);
        assertTrue(FactoryConsole.mayTravel(service, own, traveler, false));
        service.setDestination(traveler, foreign);
        service.invite(foreign, owner, traveler);
        assertFalse(FactoryConsole.mayTravel(service, foreign, traveler, false));
        assertTrue(FactoryConsole.mayTravel(service, foreign, traveler, true));
        service.accept(foreign, traveler);
        assertTrue(FactoryConsole.mayTravel(service, foreign, traveler, false));
        service.setPermission(foreign, owner, traveler, "cmd_tp", false);
        assertFalse(FactoryConsole.mayTravel(service, foreign, traveler, false));
        assertFalse(FactoryConsole.mayTravel(service, "factory:missing", traveler, true));
    }

    @Test
    void refusesBeforeLoadingForUnauthorizedPlayersAndReportsCapacity() throws Exception {
        var service = FactoryService.open(directory.resolve("registry.dat"));
        UUID owner = UUID.randomUUID(), visitor = UUID.randomUUID();
        service.register("factory:one", owner);
        var loads = new AtomicInteger();
        assertEquals(FactoryAdmission.Result.NOT_FACTORY,
            FactoryAdmission.check(service, "minecraft:overworld", owner, false, () -> { loads.incrementAndGet(); return true; }));
        assertEquals(FactoryAdmission.Result.DENIED,
            FactoryAdmission.check(service, "factory:one", visitor, false, () -> { loads.incrementAndGet(); return true; }));
        assertEquals(0, loads.get());
        assertEquals(FactoryAdmission.Result.FULL,
            FactoryAdmission.check(service, "factory:one", owner, false, () -> { loads.incrementAndGet(); return false; }));
        assertEquals(FactoryAdmission.Result.ALLOWED,
            FactoryAdmission.check(service, "factory:one", owner, false, () -> { loads.incrementAndGet(); return true; }));
        assertEquals(2, loads.get());
        assertEquals(FactoryCapacity.FULL_MESSAGE, FactoryAdmission.message(FactoryAdmission.Result.FULL));
    }

    @Test
    void invitedMembersCanReturnUnlessExplicitlyDenied() throws Exception {
        var service = FactoryService.open(directory.resolve("registry.dat"));
        UUID owner = UUID.randomUUID(), member = UUID.randomUUID();
        service.register("factory:one", owner);
        service.invite("factory:one", owner, member);
        service.accept("factory:one", member);
        assertEquals(FactoryAdmission.Result.ALLOWED,
            FactoryAdmission.check(service, "factory:one", member, false, () -> true));
        service.setPermission("factory:one", owner, member, "teleport", false);
        assertEquals(FactoryAdmission.Result.DENIED,
            FactoryAdmission.check(service, "factory:one", member, false, () -> true));
        assertEquals(FactoryAdmission.Result.ALLOWED,
            FactoryAdmission.check(service, "factory:one", member, true, () -> true));
    }

    @Test
    void moveDefaultsToAllowedButExplicitDenialBlocksAdmissionWithoutLoading() throws Exception {
        var service = FactoryService.open(directory.resolve("registry.dat"));
        UUID owner = UUID.randomUUID(), guest = UUID.randomUUID();
        service.register("factory:one", owner);
        service.setPermission("factory:one", owner, guest, "teleport", true);
        assertEquals(FactoryAdmission.Result.ALLOWED,
            FactoryAdmission.check(service, "factory:one", guest, false, () -> true));
        service.setPermission("factory:one", owner, guest, "move", false);
        var loads = new AtomicInteger();
        assertEquals(FactoryAdmission.Result.DENIED,
            FactoryAdmission.check(service, "factory:one", guest, false, () -> { loads.incrementAndGet(); return true; }));
        assertEquals(0, loads.get());
        service.clearPermission("factory:one", owner, guest, "move");
        assertEquals(FactoryAdmission.Result.ALLOWED,
            FactoryAdmission.check(service, "factory:one", guest, false, () -> true));
        service.setPublicPermission("factory:one", owner, "move", false);
        assertEquals(FactoryAdmission.Result.DENIED,
            FactoryAdmission.check(service, "factory:one", guest, false, () -> true));
        var restarted = FactoryService.open(directory.resolve("registry.dat"));
        assertEquals(FactoryAdmission.Result.DENIED,
            FactoryAdmission.check(restarted, "factory:one", guest, false, () -> true));
        assertEquals(FactoryAdmission.Result.ALLOWED,
            FactoryAdmission.check(service, "factory:one", guest, true, () -> true));
    }

    @Test
    void factoryCommandPermissionIsIndependentFromLoginAndGeneralAdmission() throws Exception {
        var service = FactoryService.open(directory.resolve("registry.dat"));
        UUID owner = UUID.randomUUID(), guest = UUID.randomUUID();
        service.register("factory:one", owner);
        service.setPermission("factory:one", owner, guest, "teleport", true);
        assertTrue(FactoryAdmission.mayUseGear(service, "factory:one", guest, false));
        service.setPermission("factory:one", owner, guest, "cmd_tp", false);
        assertFalse(FactoryAdmission.mayUseGear(service, "factory:one", guest, false));
        assertEquals(FactoryAdmission.Result.ALLOWED,
            FactoryAdmission.check(service, "factory:one", guest, false, () -> true));
        assertTrue(FactoryAdmission.mayUseGear(service, "factory:one", guest, true));
    }
}
