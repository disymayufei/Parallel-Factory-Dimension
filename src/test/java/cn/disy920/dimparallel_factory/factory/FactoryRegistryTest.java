package cn.disy920.dimparallel_factory.factory;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FactoryRegistryTest {
    private final UUID owner = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private final UUID guest = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void historicalInvitationsWithoutSenderStillWork() {
        var registry = new FactoryRegistry();
        registry.register("factory:one", owner);
        registry.invite("factory:one", owner, guest);
        var old = registry.write();
        old.getList("factories", 10).getCompound(0).getList("invitations", 10).getCompound(0).remove("sender");
        var restored = FactoryRegistry.read(old);
        assertEquals(owner, restored.inviteSenders(guest).get("factory:one"));
        restored.accept("factory:one", guest);
        assertTrue(restored.isMember("factory:one", guest));
    }

    @Test
    void permissionExplanationMatchesRealPrecedenceAndRequiresManager() {
        var registry=new FactoryRegistry();registry.register("factory:one",owner);
        assertEquals(FactoryRegistry.PermissionSource.OWNER,registry.explain("factory:one",owner,owner,"break_block").source());
        assertEquals(FactoryRegistry.PermissionSource.DEFAULT,registry.explain("factory:one",owner,guest,"break_block").source());
        assertEquals(FactoryRegistry.PermissionSource.DEFAULT,registry.explainPublic("factory:one",owner,"break_block").source());
        registry.setPublicPermission("factory:one",owner,"break_block",true);
        assertTrue(registry.explainPublic("factory:one",owner,"break_block").allowed());
        assertEquals(FactoryRegistry.PermissionSource.PUBLIC,registry.explain("factory:one",owner,guest,"break_block").source());
        registry.invite("factory:one",owner,guest);registry.accept("factory:one",guest);
        assertEquals(FactoryRegistry.PermissionSource.MEMBER,registry.explain("factory:one",owner,guest,"break_block").source());
        registry.setPermission("factory:one",owner,guest,"break_block",false);
        var decision=registry.explain("factory:one",owner,guest,"break_block");
        assertEquals(FactoryRegistry.PermissionSource.EXPLICIT,decision.source());assertFalse(decision.allowed());
        assertEquals(registry.allows("factory:one",guest,"break_block"),decision.allowed());
        assertFalse(registry.explain("factory:one",owner,guest,"admin").allowed());
        assertThrows(SecurityException.class,()->registry.explain("factory:one",guest,owner,"break_block"));
        assertThrows(IllegalArgumentException.class,()->registry.explain("factory:one",owner,guest,"trusted"));
    }

    @Test
    void assignmentIsStableAndSlotsCannotBeReused() {
        var registry = new FactoryRegistry();
        registry.register("factory:one", owner);
        assertEquals("factory:one", registry.ownedBy(owner).orElseThrow());
        assertThrows(IllegalStateException.class, () -> registry.register("factory:two", owner));
        assertThrows(IllegalStateException.class, () -> registry.register("factory:one", guest));
    }

    @Test
    void invitationRequiresAcceptanceAndIsBoundToFactory() {
        var registry = new FactoryRegistry();
        registry.register("factory:one", owner);
        registry.invite("factory:one", owner, guest);
        assertFalse(registry.isMember("factory:one", guest));
        assertThrows(IllegalStateException.class, () -> registry.accept("factory:two", guest));
        registry.accept("factory:one", guest);
        assertTrue(registry.isMember("factory:one", guest));
        assertTrue(registry.allows("factory:one", guest, "place_block"));
        assertTrue(registry.allows("factory:one", guest, "break_block"));
        assertTrue(registry.allows("factory:one", guest, "teleport"));
        assertFalse(registry.allows("factory:one", guest, "admin"));
    }

    @Test
    void permissionIsOwnerOrExplicitGrantAndUnregisteredIsUnmanaged() {
        var registry = new FactoryRegistry();
        registry.register("factory:one", owner);
        assertTrue(registry.allows("factory:one", owner, "place_block"));
        assertFalse(registry.allows("factory:one", guest, "place_block"));
        registry.setPermission("factory:one", owner, guest, "place_block", true);
        assertTrue(registry.allows("factory:one", guest, "place_block"));
        assertThrows(SecurityException.class, () -> registry.setPermission("factory:one", guest, guest, "break_block", true));
        assertTrue(registry.allows("minecraft:overworld", guest, "place_block"));
    }

    @Test
    void registryRoundTripsOwnersMembersInvitationsAndGrants() {
        var registry = new FactoryRegistry();
        var pending = UUID.fromString("00000000-0000-0000-0000-000000000003");
        registry.register("factory:one", owner);
        registry.invite("factory:one", owner, guest);
        registry.accept("factory:one", guest);
        registry.setPermission("factory:one", owner, guest, "place_block", true);
        registry.invite("factory:one", owner, pending);
        var restored = FactoryRegistry.read(registry.write());
        assertEquals("factory:one", restored.ownedBy(owner).orElseThrow());
        assertTrue(restored.isMember("factory:one", guest));
        assertTrue(restored.allows("factory:one", guest, "place_block"));
        restored.accept("factory:one", pending);
        assertTrue(restored.isMember("factory:one", pending));
    }

    @Test
    void malformedFactoryListCannotSilentlyRemoveProtection() {
        CompoundTag data = new CompoundTag();
        data.putInt("version", 1);
        ListTag factories = new ListTag();
        factories.add(StringTag.valueOf("not a factory record"));
        data.put("factories", factories);
        assertThrows(IllegalArgumentException.class, () -> FactoryRegistry.read(data));
    }

    @Test
    void explicitPlayerDenialOverridesPublicAllowAndPersists() {
        var registry = new FactoryRegistry();
        registry.register("factory:one", owner);
        registry.setPublicPermission("factory:one", owner, "door", true);
        assertTrue(registry.allows("factory:one", guest, "door"));
        registry.setPermission("factory:one", owner, guest, "door", false);
        assertFalse(registry.allows("factory:one", guest, "door"));
        var restored = FactoryRegistry.read(registry.write());
        assertFalse(restored.allows("factory:one", guest, "door"));
        restored.clearPermission("factory:one", owner, guest, "door");
        assertTrue(restored.allows("factory:one", guest, "door"));
    }

    @Test
    void rejectsUnknownAndWrongTargetPermissionChanges() {
        var registry = new FactoryRegistry();
        registry.register("factory:one", owner);
        assertThrows(IllegalArgumentException.class, () -> registry.setPermission("factory:one", owner, guest, "dispenser", true));
        assertThrows(IllegalArgumentException.class, () -> registry.setPermission("factory:one", owner, guest, "unknown_flag", true));
        assertThrows(IllegalArgumentException.class, () -> registry.setPublicPermission("factory:one", owner, "admin", true));
    }
}
