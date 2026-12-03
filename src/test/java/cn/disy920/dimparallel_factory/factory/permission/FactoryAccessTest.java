package cn.disy920.dimparallel_factory.factory.permission;

import cn.disy920.dimparallel_factory.factory.FactoryRegistry;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FactoryAccessTest {
    private final UUID owner = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private final UUID visitor = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void factoryWorldFailsClosedBeforeRegistrationButOrdinaryWorldIsUnaffected() {
        var registry = new FactoryRegistry();
        assertFalse(FactoryAccess.allows(registry, true, "factory:one", visitor, "break_block", false));
        assertTrue(FactoryAccess.allows(registry, false, "minecraft:overworld", visitor, "break_block", false));
        assertTrue(FactoryAccess.allows(registry, true, "factory:one", visitor, "break_block", true));
    }

    @Test
    void ownerMemberAndExplicitDenialHaveExpectedPriority() {
        var registry = new FactoryRegistry();
        registry.register("factory:one", owner);
        assertTrue(FactoryAccess.allows(registry, true, "factory:one", owner, "break_block", false));
        assertFalse(FactoryAccess.allows(registry, true, "factory:one", visitor, "break_block", false));
        registry.invite("factory:one", owner, visitor);
        registry.accept("factory:one", visitor);
        assertTrue(FactoryAccess.allows(registry, true, "factory:one", visitor, "break_block", false));
        registry.setPermission("factory:one", owner, visitor, "break_block", false);
        assertFalse(FactoryAccess.allows(registry, true, "factory:one", visitor, "break_block", false));
    }

    @Test
    void actorlessActionsRequirePublicGrant() {
        var registry = new FactoryRegistry();
        registry.register("factory:one", owner);
        assertFalse(FactoryAccess.allows(registry, true, "factory:one", null, "place_block", false));
        registry.setPublicPermission("factory:one", owner, "place_block", true);
        assertTrue(FactoryAccess.allows(registry, true, "factory:one", null, "place_block", false));
        assertFalse(FactoryAccess.allows(registry, true, "factory:one", null, "unknown", false));
    }

    @Test
    void environmentControlsAreIndependentAndDoNotAffectOrdinaryDimensions() {
        var registry = new FactoryRegistry();
        registry.register("factory:one", owner);
        for (String permission : new String[] {"fire_spreading", "wither_spawn", "raid", "sculk_spread",
                "wither_destroy", "dragon_destroy", "consumptively_extinguish"}) {
            assertFalse(FactoryAccess.allows(registry, true, "factory:one", null, permission, false));
            assertTrue(FactoryAccess.allows(registry, false, "minecraft:overworld", null, permission, false));
            registry.setPublicPermission("factory:one", owner, permission, true);
            assertTrue(FactoryAccess.allows(registry, true, "factory:one", null, permission, false));
            registry.setPublicPermission("factory:one", owner, permission, false);
        }
    }

    @Test
    void witherEntryDefaultsToAllowedAndCanBeExplicitlyDenied() {
        var registry = new FactoryRegistry();
        registry.register("factory:one", owner);
        assertTrue(FactoryAccess.allows(registry, true, "factory:one", null, "wither_enter", false));
        registry.setPublicPermission("factory:one", owner, "wither_enter", false);
        assertFalse(FactoryAccess.allows(registry, true, "factory:one", null, "wither_enter", false));
        assertTrue(FactoryAccess.allows(registry, false, "minecraft:overworld", null, "wither_enter", false));
        assertFalse(FactoryAccess.allows(FactoryRegistry.read(registry.write()), true, "factory:one", null, "wither_enter", false));
    }

    @Test
    void sableInteractionPermissionsAreSeparateAndDefaultToOwnerOnly() {
        var registry = new FactoryRegistry();
        registry.register("factory:one", owner);
        assertTrue(FactoryAccess.allows(registry, true, "factory:one", owner, "sable_punch", false));
        assertFalse(FactoryAccess.allows(registry, true, "factory:one", visitor, "sable_punch", false));
        registry.setPermission("factory:one", owner, visitor, "sable_punch", true);
        assertTrue(FactoryAccess.allows(registry, true, "factory:one", visitor, "sable_punch", false));
        assertFalse(FactoryAccess.allows(registry, true, "factory:one", visitor, "sable_gizmo", false));
        assertTrue(FactoryAccess.allows(registry, false, "minecraft:overworld", visitor, "sable_gizmo", false));
    }

    @Test
    void fakePlayersNeedExplicitGrantOrPublicPermissionAndNeverInheritMembership() {
        var registry = new FactoryRegistry();
        registry.register("factory:one", owner);
        registry.invite("factory:one", owner, visitor);
        registry.accept("factory:one", visitor);
        assertFalse(FactoryAccess.allowsFakePlayer(registry, true, "factory:one", owner, "break_block"));
        assertFalse(FactoryAccess.allowsFakePlayer(registry, true, "factory:one", visitor, "break_block"));
        registry.setPermission("factory:one", owner, visitor, "break_block", true);
        assertTrue(FactoryAccess.allowsFakePlayer(registry, true, "factory:one", visitor, "break_block"));
        assertFalse(FactoryAccess.allowsFakePlayer(registry, true, "factory:one", visitor, "place_block"));
        var restored = FactoryRegistry.read(registry.write());
        assertTrue(FactoryAccess.allowsFakePlayer(restored, true, "factory:one", visitor, "break_block"));
        restored.setPermission("factory:one", owner, visitor, "break_block", false);
        restored.setPublicPermission("factory:one", owner, "break_block", true);
        assertFalse(FactoryAccess.allowsFakePlayer(restored, true, "factory:one", visitor, "break_block"));
        assertTrue(FactoryAccess.allowsFakePlayer(restored, true, "factory:one", owner, "break_block"));
        assertFalse(FactoryAccess.allowsFakePlayer(restored, true, "factory:one", owner, "unknown"));
        assertTrue(FactoryAccess.allowsFakePlayer(restored, false, "minecraft:overworld", visitor, "break_block"));
        assertFalse(FactoryAccess.allowsFakePlayer(new FactoryRegistry(), true, "factory:missing", visitor, "break_block"));
    }
}
