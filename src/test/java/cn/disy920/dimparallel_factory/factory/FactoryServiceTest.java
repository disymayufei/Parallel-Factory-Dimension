package cn.disy920.dimparallel_factory.factory;

import cn.disy920.dimparallel_factory.factory.console.FactoryDisplayName;
import cn.disy920.dimparallel_factory.factory.performance.FactoryHeat;
import cn.disy920.dimparallel_factory.factory.permission.FactoryPermissions;
import cn.disy920.dimparallel_factory.factory.vein.FactoryVein;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FactoryServiceTest {
    @TempDir Path directory;

    @Test
    void veinResetUsesFirstExtractionAndRefundsOnlyThatPlacement() throws Exception {
        var file=directory.resolve("reset.dat");
        var service=FactoryService.open(file);
        UUID owner=UUID.randomUUID();
        String id=service.ensureOwned(owner);
        int cell=135;
        service.placeVein(id,owner,cell,FactoryVein.DIAMOND);
        long firstRevision=service.veinRevision(id);
        service.resetVein(id,owner,cell,firstRevision,5000);
        assertEquals(10,FactoryVein.remaining(service.veins(id)));
        service.placeVein(id,owner,cell,FactoryVein.DIAMOND);
        long current=service.veinRevision(id);
        assertThrows(IllegalStateException.class,()->service.resetVein(id,owner,cell,firstRevision,6000));
        service.recordMineTime(id,cell,FactoryVein.DIAMOND,10000);
        service.recordMineTime(id,cell,FactoryVein.DIAMOND,20000);
        var saved=FactoryService.open(file);
        assertEquals(10000,saved.firstMined(id,cell));
        long expiry=10000+FactoryRegistry.VEIN_COOLDOWN;
        assertThrows(SecurityException.class,()->saved.resetVein(id,UUID.randomUUID(),cell,current,expiry));
        assertThrows(IllegalStateException.class,()->saved.resetVein(id,owner,cell,current,expiry-1));
        saved.resetVein(id,owner,cell,current,expiry);
        assertEquals(10,FactoryVein.remaining(FactoryService.open(file).veins(id)));
        saved.placeVein(id,owner,cell,FactoryVein.WATER);
        assertEquals(0,saved.firstMined(id,cell));
    }

    @Test
    void oldVeinMapKeepsUnknownHistoryUntilChecked() {
        UUID owner=UUID.randomUUID();
        String id="dimparallel_factory:factory/old";
        var r=new FactoryRegistry();
        r.register(id,owner);
        r.placeVein(id,owner,0,FactoryVein.IRON);
        var tag=r.write();
        tag.getList("factories",net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).remove("vein_first_mined");
        var legacy=FactoryRegistry.read(tag);
        assertEquals(-1,legacy.firstMined(id,0));
        assertThrows(IllegalStateException.class,()->legacy.resetVein(id,owner,0,legacy.veinRevision(id),10000));
        assertEquals(-1,FactoryRegistry.read(legacy.write()).firstMined(id,0));
    }

    @Test
    void chunkPinLimitsGrandfatherExistingPinsUntilLockAndSurviveReopen() throws Exception {
        Path file=directory.resolve("pins.dat");
        var service=FactoryService.open(file);
        UUID owner=UUID.randomUUID(), guest=UUID.randomUUID();
        String id=service.ensureOwned(owner), other=service.ensureOwned(guest);
        int full=FactoryChunkPins.limit(FactoryHeat.Stage.NORMAL);
        assertEquals(40,full);
        assertThrows(SecurityException.class,()->service.setPin(id,guest,0,true,full));
        for (int cell=0;cell<full;cell++) service.setPin(id,owner,cell,true,full);
        for (var stage: java.util.List.of(FactoryHeat.Stage.WATCH, FactoryHeat.Stage.WARN, FactoryHeat.Stage.HALF, FactoryHeat.Stage.LOW)) {
            int cap=FactoryChunkPins.limit(stage);
            assertEquals(stage.divisor==1?20:stage.divisor==2?10:5,cap);
            assertThrows(IllegalStateException.class,()->service.setPin(id,owner,40,true,cap));
            assertEquals(40,service.chunkPins(id).size());
        }
        service.setPin(id,owner,0,false,5);
        service.setPin(other,guest,0,true,full);
        assertEquals(39,FactoryService.open(file).chunkPins(id).size());
        service.heatLock(id,1);
        var saved=FactoryService.open(file);
        assertEquals(java.util.Set.of(0),saved.chunkPins(other));
        assertTrue(saved.chunkPins(id).isEmpty());
        assertThrows(IllegalStateException.class,()->saved.setPin(id,owner,0,true,FactoryChunkPins.limit(FactoryHeat.Stage.LOCKED)));
    }

    @Test
    void plannedChunksRespectBoundsPermissionsAndIndependentPersistentBudgets() throws Exception {
        var file = directory.resolve("veins.dat");
        var service = FactoryService.open(file);
        UUID owner = UUID.randomUUID(), manager = UUID.randomUUID();
        String first = service.ensureOwned(owner), second = service.ensureOwned(manager);
        assertThrows(SecurityException.class, () -> service.placeVein(first, manager, 0, FactoryVein.WATER));
        service.setPermission(first, owner, manager, "admin", true);
        assertThrows(IllegalArgumentException.class, () -> service.placeVein(first, manager, 256, FactoryVein.COAL));
        service.placeVein(first, manager, 0, FactoryVein.HARDENED_DIAMOND);
        assertThrows(IllegalArgumentException.class, () -> service.placeVein(first, owner, 0, FactoryVein.COAL));
        assertThrows(IllegalArgumentException.class, () -> service.placeVein(first, owner, 255, FactoryVein.GOLD));
        service.placeVein(first, owner, 255, FactoryVein.IRON);
        var saved = FactoryService.open(file);
        assertEquals(0, FactoryVein.remaining(saved.veins(first)));
        assertEquals(10, FactoryVein.remaining(saved.veins(second)));
        assertEquals(FactoryVein.HARDENED_DIAMOND, saved.veins(first).get(FactoryVein.cell(-8,-8)));
        assertEquals(FactoryVein.IRON, saved.veins(first).get(FactoryVein.cell(7,7)));
        assertEquals(-1, FactoryVein.cell(-9,0));
    }

    @Test
    void batchInvitesAreAtomicDeduplicatedAndKeepTheirSenderAcrossRestart() throws Exception {
        var file = directory.resolve("invitations.dat");
        var service = FactoryService.open(file);
        UUID sender = UUID.randomUUID(), otherOwner = UUID.randomUUID(), guest = UUID.randomUUID();
        String own = service.ensureOwned(sender), other = service.ensureOwned(otherOwner);
        var both = java.util.List.of(own, other);
        assertThrows(SecurityException.class, () -> service.inviteAll(both, sender, guest));
        assertTrue(service.invitationsFor(guest).isEmpty());
        service.setPermission(other, otherOwner, sender, "admin", true);
        assertEquals(2, service.inviteAll(both, sender, guest));
        assertEquals(0, service.inviteAll(both, sender, guest));
        var restored = FactoryService.open(file);
        assertEquals(java.util.Map.of(own, sender, other, sender), restored.inviteSenders(guest));
        restored.decline(other, guest);
        restored.accept(own, guest);
        assertThrows(IllegalStateException.class, () -> restored.accept(other, guest));
        var finalState = FactoryService.open(file);
        assertTrue(finalState.isMember(own, guest));
        assertFalse(finalState.isMember(other, guest));
        assertTrue(finalState.invitationsFor(guest).isEmpty());
    }

    @Test
    void delegatedDestinationAndExplicitClearSurviveRestart() throws Exception {
        var file = directory.resolve("destinations.dat");
        var service = FactoryService.open(file);
        UUID operator = UUID.randomUUID(), subject = UUID.randomUUID();
        String dimension = service.ensureOwned(subject);
        service.setDestination(subject, dimension);
        assertEquals(dimension, FactoryStore.load(file).destination(subject));
        var restored = FactoryService.open(file);
        restored.setDestination(subject, "");
        var registry = FactoryStore.load(file);
        assertEquals("", registry.destination(subject));
        assertNull(registry.destination(operator));
    }

    @Test
    void consoleNamesAndManualUnloadsSurviveRestart() throws Exception {
        var file = directory.resolve("console.dat");
        var service = FactoryService.open(file);
        UUID owner = UUID.randomUUID(), manager = UUID.randomUUID();
        String id = service.ensureOwned(owner);
        assertThrows(SecurityException.class, () -> service.rename(id, manager, "仓库"));
        service.setPermission(id, owner, manager, "admin", true);
        service.rename(id, manager, FactoryDisplayName.stripOwnerPrefix("Disy920", " Disy920的Disy920的黄铜厂 "));
        service.suspend(id, true);
        var reopened = FactoryService.open(file);
        assertEquals("黄铜厂", reopened.suffix(id));
        assertTrue(reopened.suspended(id));
        assertTrue(reopened.canManage(id, manager));
        assertEquals(id, reopened.ownedBy(owner).orElseThrow());
        reopened.rename(id, owner, "");
        reopened.suspend(id, false);
        assertEquals("工厂维度", FactoryDisplayName.suffixOrDefault(FactoryService.open(file).suffix(id)));
        assertFalse(FactoryService.open(file).suspended(id));
    }

    @Test
    void simultaneousAllocationAndSharingKeepEachOwnerWorldAfterRestart() throws Exception {
        var file = directory.resolve("stable-allocation.dat");
        var service = FactoryService.open(file);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        var start = new java.util.concurrent.CountDownLatch(1);
        try {
            var requests = new java.util.ArrayList<java.util.concurrent.Future<String>>();
            for (int i = 0; i < 32; i++) {
                UUID player = (i % 2 == 0) ? first : second;
                requests.add(pool.submit(() -> { start.await(); return service.ensureOwned(player); }));
            }
            start.countDown();
            String firstWorld = requests.get(0).get(30, java.util.concurrent.TimeUnit.SECONDS);
            String secondWorld = requests.get(1).get(30, java.util.concurrent.TimeUnit.SECONDS);
            assertNotEquals(firstWorld, secondWorld);
            for (int i = 0; i < requests.size(); i++) {
                assertEquals(i % 2 == 0 ? firstWorld : secondWorld,
                    requests.get(i).get(30, java.util.concurrent.TimeUnit.SECONDS));
            }
            assertFalse(service.isMember(firstWorld, second));
            service.invite(firstWorld, first, second);
            assertFalse(service.isMember(firstWorld, second));
            service.accept(firstWorld, second);
            var restarted = FactoryService.open(file);
            assertEquals(firstWorld, restarted.ensureOwned(first));
            assertEquals(secondWorld, restarted.ensureOwned(second));
            assertTrue(restarted.isMember(firstWorld, second));
            assertEquals(first, restarted.ownerOf(firstWorld).orElseThrow());
            assertEquals(second, restarted.ownerOf(secondWorld).orElseThrow());
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    @Test
    void concurrentReadersSeeCompletePermissionSnapshotsDuringWrites() throws Exception {
        var file=directory.resolve("concurrent-factories.dat");
        var service=FactoryService.open(file);
        UUID owner=UUID.randomUUID(), guest=UUID.randomUUID();
        service.register("factory:one",owner);
        var executor=java.util.concurrent.Executors.newFixedThreadPool(5);
        var ready=new java.util.concurrent.CountDownLatch(5);
        var start=new java.util.concurrent.CountDownLatch(1);
        var writing=new java.util.concurrent.atomic.AtomicBoolean(true);
        try {
            var writer=executor.submit(()->{
                ready.countDown();start.await();
                try {
                    for(int i=0;i<60;i++) {
                        service.setPermission("factory:one",owner,guest,"break_block",true);
                        service.clearPermission("factory:one",owner,guest,"break_block");
                    }
                } finally { writing.set(false); }
                return null;
            });
            var readers=new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
            for(int i=0;i<4;i++) readers.add(executor.submit(()->{
                ready.countDown();start.await();int count=0;
                do {
                    var decision=service.explain("factory:one",owner,guest,"break_block");
                    boolean valid=decision.source()==FactoryRegistry.PermissionSource.EXPLICIT && decision.allowed()
                        || decision.source()==FactoryRegistry.PermissionSource.DEFAULT && !decision.allowed();
                    if(!valid) {
                        throw new AssertionError("Observed partial permission: "+decision);
                    }
                    count++;
                } while(writing.get() || count<1000);
                return count;
            }));
            assertTrue(ready.await(10,java.util.concurrent.TimeUnit.SECONDS));start.countDown();
            writer.get(30,java.util.concurrent.TimeUnit.SECONDS);
            for(var reader:readers) assertTrue(reader.get(30,java.util.concurrent.TimeUnit.SECONDS)>=1000);
            var reloaded=FactoryService.open(file).explain("factory:one",owner,guest,"break_block");
            assertEquals(FactoryRegistry.PermissionSource.DEFAULT,reloaded.source());assertFalse(reloaded.allowed());
        } finally {
            writing.set(false);start.countDown();executor.shutdownNow();
            assertTrue(executor.awaitTermination(10,java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    @Test
    void delegatedAdminCanManageOnlyTheGrantedFactoryAndAllIncludesAdmin() throws Exception {
        var file = directory.resolve("admin-factories.dat");
        var service = FactoryService.open(file);
        UUID owner=UUID.randomUUID(), admin=UUID.randomUUID(), visitor=UUID.randomUUID(), other=UUID.randomUUID();
        service.register("factory:one", owner);
        service.register("factory:two", other);
        assertThrows(SecurityException.class, () -> service.setPublicPermission("factory:one", admin, "door", true));
        service.setPermission("factory:one", owner, admin, "admin", true);
        var loaded=FactoryService.open(file);
        assertTrue(loaded.canManage("factory:one", admin));
        assertEquals(java.util.Set.of("factory:one"), loaded.delegatedTo(admin));
        assertFalse(loaded.canManage("factory:two", admin));
        loaded.setPermission("factory:one", admin, visitor, "all", true);
        assertTrue(loaded.canManage("factory:one", visitor));
        assertTrue(loaded.permits(true, "factory:one", visitor, "teleport", false));
        assertFalse(loaded.permitsFakePlayer(true, "factory:one", visitor, "admin"));
        assertTrue(loaded.allowsStayAfterSet("factory:one", admin, owner, "all", false));
        assertThrows(IllegalArgumentException.class, () -> loaded.revoke("factory:one", admin, owner));
        loaded.clearPermission("factory:one", admin, visitor, "all");
        assertFalse(loaded.canManage("factory:one", visitor));
        assertThrows(SecurityException.class, () -> loaded.setPublicPermission("factory:two", admin, "door", true));
        loaded.setPermission("factory:one", owner, admin, "admin", false);
        assertFalse(loaded.canManage("factory:one", admin));
        assertTrue(loaded.delegatedTo(admin).isEmpty());
        assertThrows(SecurityException.class, () -> loaded.setPublicPermission("factory:one", admin, "door", true));
        assertTrue(loaded.canManage("factory:one", owner));
        assertFalse(loaded.canManage("factory:missing", owner));
    }

    @Test
    void trustedExpandsToPlayerActionsButNeverAdminAndClearPreviewsEntry() throws Exception {
        var file = directory.resolve("factories.dat");
        var service = FactoryService.open(file);
        UUID owner = UUID.randomUUID(), guest = UUID.randomUUID();
        service.register("factory:one", owner);
        service.setPermission("factory:one", owner, guest, "trusted", true);
        var restored = FactoryService.open(file);
        assertTrue(restored.permits(true, "factory:one", guest, "break_block", false));
        assertTrue(restored.permits(true, "factory:one", guest, "teleport", false));
        assertFalse(restored.permits(true, "factory:one", guest, "admin", false));
        assertFalse(restored.allowsStayAfterClear("factory:one", owner, guest, "trusted"));
        restored.setPermission("factory:one", owner, guest, "break_block", false);
        assertFalse(restored.permits(true, "factory:one", guest, "break_block", false));
        restored.clearPermission("factory:one", owner, guest, "trusted");
        assertFalse(restored.permits(true, "factory:one", guest, "teleport", false));
        assertFalse(restored.permits(true, "factory:one", guest, "break_block", false));
        restored.setPublicPermission("factory:one", owner, "break_block", true);
        restored.setPermission("factory:one", owner, guest, "trusted", false);
        assertFalse(restored.permits(true, "factory:one", guest, "break_block", false));
        assertFalse(restored.permits(true, "factory:one", guest, "move", false));
        assertFalse(FactoryService.open(file).permits(true, "factory:one", guest, "break_block", false));
        assertFalse(FactoryPermissions.environmentPermissions().contains("trusted"));
    }

    @Test
    void membershipRevocationClearsGrantsButPreservesExplicitDenialsAcrossRestart() throws Exception {
        var file = directory.resolve("factories.dat");
        var service = FactoryService.open(file);
        UUID owner = UUID.randomUUID(), member = UUID.randomUUID(), attacker = UUID.randomUUID();
        service.register("factory:one", owner);
        service.invite("factory:one", owner, member);
        service.accept("factory:one", member);
        service.setPermission("factory:one", owner, member, "break_block", true);
        service.setPermission("factory:one", owner, member, "door", false);
        service.setPublicPermission("factory:one", owner, "door", true);
        assertEquals(java.util.Set.of("factory:one"), service.memberOf(member));
        assertThrows(SecurityException.class, () -> service.revoke("factory:one", attacker, member));
        assertThrows(IllegalArgumentException.class, () -> service.revoke("factory:one", owner, owner));
        service.revoke("factory:one", owner, member);
        var reloaded = FactoryService.open(file);
        assertFalse(reloaded.isMember("factory:one", member));
        assertFalse(reloaded.allows("factory:one", member, "break_block"));
        assertFalse(reloaded.allows("factory:one", member, "door"));
        assertTrue(reloaded.memberOf(member).isEmpty());
        assertThrows(IllegalStateException.class, () -> reloaded.accept("factory:one", member));
    }

    @Test
    void previewRevocationDoesNotMutateAndRespectsPublicAndExplicitPermissions() throws Exception {
        var file = directory.resolve("factories.dat");
        var service = FactoryService.open(file);
        UUID owner = UUID.randomUUID(), member = UUID.randomUUID(), other = UUID.randomUUID();
        service.register("factory:one", owner);
        service.invite("factory:one", owner, member);
        service.accept("factory:one", member);
        assertFalse(service.allowsAfterRevoke("factory:one", owner, member, "teleport"));
        assertTrue(service.isMember("factory:one", member));
        assertTrue(FactoryService.open(file).isMember("factory:one", member));
        service.setPublicPermission("factory:one", owner, "teleport", true);
        assertTrue(service.allowsAfterRevoke("factory:one", owner, member, "teleport"));
        service.setPermission("factory:one", owner, member, "teleport", false);
        assertFalse(service.allowsAfterRevoke("factory:one", owner, member, "teleport"));
        assertThrows(SecurityException.class, () -> service.allowsAfterRevoke("factory:one", other, member, "teleport"));
        assertThrows(IllegalArgumentException.class, () -> service.allowsAfterRevoke("factory:one", owner, owner, "teleport"));
    }

    @Test
    void previewChangingTeleportPermissionsAccountsForMembershipAndOverrides() throws Exception {
        var service = FactoryService.open(directory.resolve("factories.dat"));
        UUID owner = UUID.randomUUID(), member = UUID.randomUUID(), visitor = UUID.randomUUID();
        service.register("factory:one", owner);
        service.invite("factory:one", owner, member);
        service.accept("factory:one", member);
        service.setPublicPermission("factory:one", owner, "teleport", true);
        assertTrue(service.allowsAfterPublicSet("factory:one", owner, member, "teleport", false));
        assertFalse(service.allowsAfterPublicSet("factory:one", owner, visitor, "teleport", false));
        assertTrue(service.allows("factory:one", visitor, "teleport"));
        service.setPublicPermission("factory:one", owner, "teleport", false);
        service.setPermission("factory:one", owner, visitor, "teleport", true);
        assertFalse(service.allowsAfterClear("factory:one", owner, visitor, "teleport"));
        assertTrue(service.allows("factory:one", visitor, "teleport"));
    }

    @Test
    void leavingMembershipCannotRemoveExplicitDenials() throws Exception {
        var service = FactoryService.open(directory.resolve("factories.dat"));
        UUID owner = UUID.randomUUID(), member = UUID.randomUUID();
        service.register("factory:one", owner);
        service.invite("factory:one", owner, member);
        service.accept("factory:one", member);
        service.setPublicPermission("factory:one", owner, "door", true);
        service.setPermission("factory:one", owner, member, "door", false);
        assertFalse(service.allowsAfterLeave("factory:one", member, "teleport"));
        assertTrue(service.isMember("factory:one", member));
        service.leave("factory:one", member);
        assertFalse(service.allows("factory:one", member, "door"));
        assertFalse(service.isMember("factory:one", member));
    }

    @Test
    void ownerCanCancelPendingInviteAndResetExplicitPermission() throws Exception {
        var service = FactoryService.open(directory.resolve("factories.dat"));
        UUID owner = UUID.randomUUID(), invitee = UUID.randomUUID();
        service.register("factory:one", owner);
        service.invite("factory:one", owner, invitee);
        assertTrue(service.invitationsFor(invitee).contains("factory:one"));
        service.revoke("factory:one", owner, invitee);
        assertTrue(service.invitationsFor(invitee).isEmpty());
        assertThrows(IllegalStateException.class, () -> service.accept("factory:one", invitee));
        service.setPublicPermission("factory:one", owner, "door", true);
        service.setPermission("factory:one", owner, invitee, "door", false);
        assertFalse(service.allows("factory:one", invitee, "door"));
        service.clearPermission("factory:one", owner, invitee, "door");
        assertTrue(service.allows("factory:one", invitee, "door"));
    }

    @Test
    void firstUseCreatesOneStablePrivateFactoryAcrossRestarts() throws Exception {
        Path file = directory.resolve("factories.dat");
        UUID owner = UUID.randomUUID(), other = UUID.randomUUID();
        FactoryService service = FactoryService.open(file);
        String first = service.ensureOwned(owner);
        assertEquals(first, service.ensureOwned(owner));
        assertNotEquals(first, service.ensureOwned(other));
        FactoryService reloaded = FactoryService.open(file);
        assertEquals(first, reloaded.ensureOwned(owner));
        assertEquals(owner, reloaded.ownerOf(first).orElseThrow());
    }

    @Test
    void changesPersistAcrossServiceRestart() throws Exception {
        Path file = directory.resolve("factories.dat");
        UUID owner = UUID.randomUUID();
        UUID guest = UUID.randomUUID();
        FactoryService service = FactoryService.open(file);
        service.register("factory:one", owner);
        service.invite("factory:one", owner, guest);
        service.accept("factory:one", guest);
        service.setPermission("factory:one", owner, guest, "place_block", true);

        FactoryService restarted = FactoryService.open(file);
        assertEquals("factory:one", restarted.ownedBy(owner).orElseThrow());
        assertTrue(restarted.isMember("factory:one", guest));
        assertTrue(restarted.allows("factory:one", guest, "place_block"));
    }

    @Test
    void failedWriteDoesNotPublishUnpersistedOwnership() throws Exception {
        Path parent = directory.resolve("data");
        Files.createDirectory(parent);
        Path file = parent.resolve("factories.dat");
        UUID owner = UUID.randomUUID();
        FactoryService service = FactoryService.open(file);
        Files.delete(parent);
        Files.writeString(parent, "not a directory");

        assertThrows(Exception.class, () -> service.register("factory:one", owner));
        assertTrue(service.ownedBy(owner).isEmpty());
    }

    @Test
    void failedUpdatesPreserveExistingMembershipAndPermissionsInMemoryAndOnDisk() throws Exception {
        Path parent = directory.resolve("data");
        Path held = directory.resolve("held-data");
        Path file = parent.resolve("factories.dat");
        UUID owner = UUID.randomUUID(), member = UUID.randomUUID();
        FactoryService service = FactoryService.open(file);
        service.register("factory:one", owner);
        service.invite("factory:one", owner, member);
        service.accept("factory:one", member);
        byte[] persisted = Files.readAllBytes(file);
        Files.move(parent, held);
        Files.writeString(parent, "simulated storage failure");
        try {
            assertThrows(java.io.IOException.class,
                () -> service.setPermission("factory:one", owner, member, "place_block", false));
            assertThrows(java.io.IOException.class, () -> service.revoke("factory:one", owner, member));
            assertTrue(service.isMember("factory:one", member));
            assertTrue(service.allows("factory:one", member, "place_block"));
        } finally {
            Files.delete(parent);
            Files.move(held, parent);
        }
        assertArrayEquals(persisted, Files.readAllBytes(file));
        var reopened = FactoryService.open(file);
        assertTrue(reopened.isMember("factory:one", member));
        assertTrue(reopened.allows("factory:one", member, "place_block"));
    }

    @Test
    void unauthorizedChangesNeverReachDisk() throws Exception {
        Path file = directory.resolve("factories.dat");
        UUID owner = UUID.randomUUID(), attacker = UUID.randomUUID();
        FactoryService service = FactoryService.open(file);
        service.register("factory:one", owner);
        assertThrows(SecurityException.class,
            () -> service.setPermission("factory:one", attacker, attacker, "break_block", true));
        assertFalse(FactoryService.open(file).allows("factory:one", attacker, "break_block"));
    }

    @Test
    void invalidDimensionIsRejectedBeforeItCanBePersisted() throws Exception {
        Path file = directory.resolve("factories.dat");
        FactoryService service = FactoryService.open(file);
        assertThrows(IllegalArgumentException.class, () -> service.register("minecraft:Bad Id", UUID.randomUUID()));
        assertFalse(Files.exists(file));
    }

    @Test
    void registeredFactoryOwnershipCanBeQueriedWithoutExposingMutableState() throws Exception {
        UUID owner = UUID.randomUUID();
        FactoryService service = FactoryService.open(directory.resolve("factories.dat"));
        service.register("factory:one", owner);
        assertEquals(owner, service.ownerOf("factory:one").orElseThrow());
        assertTrue(service.ownerOf("factory:missing").isEmpty());
    }

    @Test
    void actorlessAutomationPermissionPersistsAndOnlyOwnerCanChangeIt() throws Exception {
        Path file = directory.resolve("factories.dat");
        UUID owner = UUID.randomUUID(), attacker = UUID.randomUUID();
        FactoryService service = FactoryService.open(file);
        service.register("factory:one", owner);
        assertFalse(service.permits(true, "factory:one", null, "place_block", false));
        assertThrows(SecurityException.class,
            () -> service.setPublicPermission("factory:one", attacker, "place_block", true));
        service.setPublicPermission("factory:one", owner, "place_block", true);
        assertTrue(FactoryService.open(file).permits(true, "factory:one", null, "place_block", false));
    }
}
