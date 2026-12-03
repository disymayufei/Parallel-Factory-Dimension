package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.factory.FactoryService;

import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FactoryGuiSnapshotTest {
    @TempDir Path directory;

    @Test
    void managersCanToggleEachNaturalSpawnCategoryForOneFactory() throws Exception {
        Path file = directory.resolve("spawn-rules.dat");
        var service = FactoryService.open(file);
        UUID owner = UUID.randomUUID(), manager = UUID.randomUUID(), visitor = UUID.randomUUID();
        String first = service.ensureOwned(owner), other = service.ensureOwned(visitor);
        service.setPermission(first, owner, manager, "admin", true);
        for (String rule : java.util.List.of("natural_monster_spawn", "natural_creature_spawn")) {
            assertTrue(FactoryGuiSnapshot.create(service, first, manager, null).entries().stream()
                .anyMatch(row -> row.permission().equals(rule) && row.allowed()));
            assertFalse(FactoryGuiSnapshot.create(service, first, manager, visitor).entries().stream()
                .anyMatch(row -> row.permission().equals(rule)));
            assertThrows(SecurityException.class, () -> service.setPublicPermission(first, visitor, rule, false));
        }
        service.setPublicPermission(first, manager, "natural_monster_spawn", false);
        var saved = FactoryService.open(file);
        assertFalse(saved.permits(true, first, null, "natural_monster_spawn", false));
        assertTrue(saved.permits(true, first, null, "natural_creature_spawn", false));
        assertTrue(saved.permits(true, other, null, "natural_monster_spawn", false));
        saved.clearPublicPermission(first, manager, "natural_monster_spawn");
        assertTrue(saved.permits(true, first, null, "natural_monster_spawn", false));
    }

    @Test
    void onlyManagersCanReadAndPlayerStateKeepsInheritanceSeparateFromDenial() throws Exception {
        var service=FactoryService.open(directory.resolve("factory.dat"));
        UUID owner=UUID.randomUUID(), guest=UUID.randomUUID(), outsider=UUID.randomUUID();
        service.register("dimparallel_factory:factory/example",owner);
        service.setPermission("dimparallel_factory:factory/example",owner,guest,"place_block",false);
        var snapshot=FactoryGuiSnapshot.create(service,"dimparallel_factory:factory/example",owner,guest);
        var place=snapshot.entries().stream().filter(row->row.permission().equals("place_block")).findFirst().orElseThrow();
        assertEquals("EXPLICIT",place.source());assertFalse(place.allowed());
        var door=snapshot.entries().stream().filter(row->row.permission().equals("door")).findFirst().orElseThrow();
        assertEquals("DEFAULT",door.source());assertFalse(door.allowed());
        assertThrows(SecurityException.class,()->FactoryGuiSnapshot.create(service,"dimparallel_factory:factory/example",outsider,guest));
        var global=FactoryGuiSnapshot.create(service,"dimparallel_factory:factory/example",owner,null);
        assertTrue(global.entries().stream().anyMatch(row->row.permission().equals("raid")));
        assertFalse(snapshot.entries().stream().anyMatch(row->row.permission().equals("raid")));
    }

    @Test
    void snapshotRoundTripsOverTheNetworkAndRejectsOversizedLists() throws Exception {
        var service=FactoryService.open(directory.resolve("codec.dat"));
        UUID owner=UUID.randomUUID(), guest=UUID.randomUUID();
        service.register("dimparallel_factory:factory/example",owner);
        var expected=FactoryGuiSnapshot.create(service,"dimparallel_factory:factory/example",owner,guest);
        var bytes=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),net.minecraft.core.RegistryAccess.EMPTY);
        try {
            FactoryGuiSnapshot.CODEC.encode(bytes,expected);
            assertEquals(expected,FactoryGuiSnapshot.CODEC.decode(bytes));
            bytes.clear();bytes.writeUtf("dimparallel_factory:factory/example",256);bytes.writeBoolean(false);bytes.writeVarInt(129);
            assertThrows(IllegalArgumentException.class,()->FactoryGuiSnapshot.CODEC.decode(bytes));
        } finally { bytes.release(); }
    }

    @Test
    void publicResetRestoresActualDefaultAndPersists() throws Exception {
        Path file = directory.resolve("public-reset.dat");
        var service = FactoryService.open(file);
        UUID owner = UUID.randomUUID(), outsider = UUID.randomUUID();
        String dimension = "dimparallel_factory:factory/reset";
        service.register(dimension, owner);
        service.setPublicPermission(dimension, owner, "explosion", true);
        assertThrows(SecurityException.class, () -> service.clearPublicPermission(dimension, outsider, "explosion"));
        service.clearPublicPermission(dimension, owner, "explosion");
        var reopened = FactoryService.open(file);
        var row = FactoryGuiSnapshot.create(reopened, dimension, owner, null).entries().stream()
            .filter(entry -> entry.permission().equals("explosion")).findFirst().orElseThrow();
        assertEquals("DEFAULT", row.source());
        assertFalse(row.allowed());
        reopened.setPublicPermission(dimension, owner, "move", false);
        reopened.clearPublicPermission(dimension, owner, "move");
        assertTrue(reopened.explainPublic(dimension, owner, "move").allowed());
    }
}
