package cn.disy920.dimparallel_factory.factory;

import java.util.UUID;
import java.nio.file.Path;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FactoryGroupTest {
    final String id = "test:factory";
    final UUID owner = UUID.randomUUID(), a = UUID.randomUUID(), b = UUID.randomUUID();
    final FactoryRegistry registry = new FactoryRegistry();

    FactoryGroupTest() {
        registry.register(id, owner);
        registry.createGroup(id, owner, "建筑组");
        registry.setGroupRule(id, owner, "建筑组", "place_block", true);
        registry.groupMember(id, owner, "建筑组", a, true);
        registry.groupMember(id, owner, "建筑组", b, true);
    }

    @Test
    void sharedEditsAndResolution() {
        assertTrue(registry.allows(id, a, "place_block"));
        assertTrue(registry.allows(id, b, "place_block"));
        assertFalse(registry.allowsFakePlayer(id, b, "place_block"));
        registry.invite(id, owner, a);
        registry.accept(id, a);
        registry.createGroup(id, owner, "观察");
        registry.setGroupRule(id, owner, "观察", "place_block", false);
        registry.groupMember(id, owner, "观察", a, true);
        assertEquals(new FactoryRegistry.PermissionDecision(false, FactoryRegistry.PermissionSource.GROUP),
            registry.explain(id, owner, a, "place_block"));
        registry.setPermission(id, owner, a, "place_block", true);
        assertTrue(registry.allows(id, a, "place_block"));
        registry.clearPermission(id, owner, a, "place_block");
        registry.deleteGroup(id, owner, "观察");
        assertTrue(registry.allows(id, a, "place_block"));
        registry.setGroupRule(id, owner, "建筑组", "place_block", null);
        assertTrue(registry.allows(id, a, "place_block")); // 回退到共同所有者的权限
        assertFalse(registry.allows(id, b, "place_block"));
    }

    @Test
    void isolationAndRevocation() {
        String other = "test:other";
        registry.register(other, UUID.randomUUID());
        assertFalse(registry.allows(other, a, "place_block"));
        assertThrows(SecurityException.class, () -> registry.groupView(id, a, "建筑组"));
        assertThrows(SecurityException.class, () -> registry.groupMember(id, a, "建筑组", b, false));
        assertThrows(IllegalArgumentException.class, () -> registry.setGroupRule(id, owner, "建筑组", "admin", true));
        registry.setPublicPermission(id, owner, "door", true);
        registry.setGroupRule(id, owner, "建筑组", "door", false);
        registry.revoke(id, owner, a);
        assertFalse(registry.allows(id, a, "door"));
        assertFalse(registry.allows(id, a, "place_block"));
        assertEquals(java.util.Set.of(b), registry.groupView(id, owner, "建筑组").players());
        registry.groupMember(id, owner, "建筑组", b, false);
        assertTrue(registry.allows(id, b, "door"));
    }

    @Test
    void diskRoundTripAndLegacyUpgrade(@TempDir Path dir) throws Exception {
        var file = dir.resolve("registry.dat");
        FactoryStore.save(file, registry);
        var service = FactoryService.open(file);
        assertTrue(service.allows(id, a, "place_block"));
        assertThrows(IllegalStateException.class, () -> service.changeGroup(r -> r.deleteGroup(id, owner, "建筑组"),
            r -> { throw new IllegalStateException("return cancelled"); }));
        assertTrue(FactoryService.open(file).allows(id, a, "place_block"));
        service.changeGroup(r -> r.setGroupRule(id, owner, "建筑组", "place_block", false), r -> {});
        assertFalse(FactoryService.open(file).allows(id, b, "place_block"));
        var legacy = registry.write();
        legacy.putInt("version", 1);
        legacy.getList("factories", Tag.TAG_COMPOUND).getCompound(0).remove("groups");
        var old = FactoryRegistry.read(legacy);
        assertTrue(old.groups(id, owner).isEmpty());
        assertEquals(owner, old.ownerOf(id).orElseThrow());
        var damaged = registry.write();
        damaged.getList("factories", Tag.TAG_COMPOUND).getCompound(0).remove("groups");
        assertThrows(IllegalArgumentException.class, () -> FactoryRegistry.read(damaged));
    }
}
