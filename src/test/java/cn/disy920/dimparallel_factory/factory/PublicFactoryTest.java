package cn.disy920.dimparallel_factory.factory;

import cn.disy920.dimparallel_factory.factory.permission.FactoryAdmission;
import cn.disy920.dimparallel_factory.factory.console.FactoryGuiSnapshot;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static cn.disy920.dimparallel_factory.factory.PublicFactory.*;
import static org.junit.jupiter.api.Assertions.*;

class PublicFactoryTest {
    @TempDir Path dir;
    private final UUID player = UUID.randomUUID();
    private final UUID manager = UUID.randomUUID();

    @Test void publicIsUniqueAndNotAPrivateSlot() throws Exception {
        Path path = dir.resolve("factories.dat");
        var service = FactoryService.open(path);
        assertTrue(service.createPublic());
        assertFalse(service.createPublic());
        assertTrue(service.ownedFactories(player).isEmpty());
        assertTrue(service.unlockForPressure(ID, key -> false).isEmpty());
        var personal = service.ensureOwned(player);
        assertFalse(service.permits(true, personal, manager, "break_block", false));
        assertTrue(service.permits(true, personal, player, "sable_gizmo", false));
        service.setPin(personal, player, 0, true, 1);
        var restored = FactoryService.open(path);
        assertFalse(restored.createPublic());
        assertEquals(2, restored.dimensions().size());
        assertEquals(personal, restored.ownedBy(player).orElseThrow());
        assertTrue(restored.chunkPins(personal).contains(0));
    }

    @Test void managementAndFixedRulesSurviveReload() throws Exception {
        Path path = dir.resolve("factories.dat");
        var service = FactoryService.open(path);
        service.createPublic();
        for (String action : new String[]{"place_block", "break_block", "use_block", "container", "redstone"}) {
            assertTrue(service.permits(true, ID, player, action, false), action);
        }
        assertFalse(service.canManage(ID, player));
        assertThrows(SecurityException.class, () -> service.setPublicPermission(ID, player, "use_block", false));
        service.setPermission(ID, OWNER, manager, "admin", true);
        assertTrue(service.canManage(ID, manager));
        var opView = FactoryGuiSnapshot.create(service, ID, OWNER, player);
        var managerView = FactoryGuiSnapshot.create(service, ID, manager, player);
        assertTrue(opView.entries().stream().anyMatch(entry -> entry.permission().equals("admin")));
        assertFalse(managerView.entries().stream().anyMatch(entry -> entry.permission().equals("admin") || fixed(entry.permission())));
        assertThrows(SecurityException.class,
            () -> FactoryGuiSnapshot.create(service, ID, player, null));
        service.setPublicPermission(ID, manager, "break_block", false);
        for (String rule : new String[]{"admin", "all"}) {
            assertThrows(SecurityException.class, () -> service.setPermission(ID, manager, player, rule, true));
            assertThrows(SecurityException.class, () -> service.clearPermission(ID, manager, manager, rule));
        }
        assertThrows(IllegalArgumentException.class, () -> service.revoke(ID, manager, manager));
        assertThrows(IllegalArgumentException.class, () -> service.invite(ID, manager, player));
        assertThrows(IllegalArgumentException.class, () -> service.setPin(ID, OWNER, 0, true, 40));
        assertThrows(IllegalArgumentException.class, () -> service.setPublicPermission(ID, OWNER, "teleport", false));
        assertThrows(IllegalArgumentException.class, () -> service.setPermission(ID, manager, player, "sable_gizmo", true));
        service.setPermission(ID, manager, player, "trusted", false);
        var restored = FactoryService.open(path);
        assertFalse(restored.permits(true, ID, UUID.randomUUID(), "break_block", false));
        assertTrue(FactoryAdmission.mayStay(restored, ID, player, false));
        assertTrue(FactoryAdmission.mayUseGear(restored, ID, player, false));
        assertFalse(restored.permits(true, ID, player, "sable_gizmo", true));
        assertTrue(restored.canManage(ID, manager));
        restored.clearPermission(ID, OWNER, manager, "admin");
        assertFalse(restored.canManage(ID, manager));
    }

    @Test void groupsCannotBypassFixedRules() {
        var registry = new FactoryRegistry();
        registry.register(ID, OWNER);
        registry.setPermission(ID, OWNER, manager, "admin", true);
        registry.createGroup(ID, manager, "builders");
        for (String rule : new String[]{"teleport", "move", "cmd_tp", "sable_gizmo", "sable_punch"}) {
            assertThrows(IllegalArgumentException.class,
                () -> registry.setGroupRule(ID, manager, "builders", rule, false));
        }
        assertThrows(SecurityException.class, () -> registry.setGroupRule(ID, manager, "builders", "admin", true));
        registry.setGroupRule(ID, manager, "builders", "place_block", false);
        registry.groupMember(ID, manager, "builders", player, true);
        assertFalse(registry.allows(ID, player, "place_block"));
        assertTrue(registry.allows(ID, player, "use_block"));
    }
}
