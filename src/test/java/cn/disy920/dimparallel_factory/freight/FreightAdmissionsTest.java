package cn.disy920.dimparallel_factory.freight;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FreightAdmissionsTest {
    @TempDir Path dir;
    private final UUID route = UUID.randomUUID();
    private final UUID owner = UUID.randomUUID();

    private CompoundTag cargo(long sequence) {
        var tag = new CompoundTag();
        tag.putUUID("owner", owner);
        tag.putUUID("route", route);
        tag.putUUID("session", owner);
        tag.putLong("sequence", sequence);
        tag.putString("description", "delivery " + sequence);
        var stack = new CompoundTag();
        stack.putString("id", "minecraft:stone");
        stack.putInt("count", 37);
        tag.put("stack", stack);
        return tag;
    }

    private Path onlySegment() throws IOException {
        try (var files = Files.newDirectoryStream(dir, "*.admissions")) {
            var paths = new ArrayList<Path>();
            files.forEach(paths::add);
            assertEquals(1, paths.size());
            return paths.getFirst();
        }
    }

    private Map<UUID, CompoundTag> reopen() throws IOException {
        Map<UUID, CompoundTag> seen = new HashMap<>();
        try (var restored = new FreightAdmissions(new FreightJournal(dir))) {
            restored.recover(route::equals, new HashSet<>(), entry ->
                assertNull(seen.put(entry.id(), entry.tag())));
        }
        return seen;
    }

    @Test
    void mixedBeltAndSynchronousTrafficDoesNotSplitOrReorderAGroupOnRollover() throws Exception {
        var expected = new ConcurrentHashMap<UUID, CompoundTag>();
        var groups = new ConcurrentLinkedQueue<List<UUID>>();
        try (var log = new FreightAdmissions(new FreightJournal(dir));
             var pool = Executors.newFixedThreadPool(5)) {
            var go = new CountDownLatch(1);
            var tasks = new ArrayList<Future<?>>();
            for (int w = 0; w < 5; w++) {
                int worker = w;
                tasks.add(pool.submit(() -> {
                    go.await();
                    for (int wave = 1; wave <= 18; wave++) {
                        if (worker >= 3) {
                            var id = UUID.randomUUID();
                            var payload = cargo(worker * 1000L + wave);
                            log.admit(id, payload);
                            expected.put(id, payload);
                        } else {
                            var rows = new ArrayList<FreightAdmissions.Withdrawal>();
                            for (int i = 0; i < 7; i++) {
                                var id = UUID.randomUUID();
                                var tag = cargo(worker * 1000L + wave * 7L + i);
                                tag.putByteArray("components", new byte[1580]);
                                var entry = new FreightFrames.Entry(id, tag);
                                rows.add(new FreightAdmissions.Withdrawal(entry, FreightFrames.encode(entry)));
                                expected.put(id, tag);
                            }
                            log.admitWithdrawn(rows);
                            groups.add(rows.stream().map(r -> r.entry().id()).toList());
                        }
                    }
                    return null;
                }));
            }
            go.countDown();
            for (var task : tasks) {
                task.get(30, TimeUnit.SECONDS);
            }
            log.seal();
            var files = new HashMap<UUID, List<UUID>>();
            try (var paths = Files.newDirectoryStream(dir, "*.admissions")) {
                int segments = 0;
                for (var path : paths) {
                    segments++;
                    var ids = new ArrayList<UUID>();
                    assertTrue(FreightFrames.read(path, entry -> {
                        ids.add(entry.id());
                        assertNull(files.put(entry.id(), ids));
                    }));
                }
                assertTrue(segments >= 3);
            }
            assertEquals(414, expected.size());
            assertEquals(expected, reopen());
            for (var group : groups) {
                var segment = files.get(group.getFirst());
                int at = segment.indexOf(group.getFirst());
                assertEquals(group, segment.subList(at, at + 7));
                assertTrue(log.complete(group.getFirst()));
                expected.remove(group.getFirst());
            }
            log.commit(log.seal());
        }
        assertEquals(expected, reopen());
    }

    @Test
    void failedInPlaceRollbackKeepsTheEntirePreviousPrefixIncludingUncheckpointedReceipts() throws Exception {
        var original = UUID.randomUUID();
        var later = UUID.randomUUID();
        var first = new FreightFrames.Entry(original, cargo(1));
        var second = new FreightFrames.Entry(later, cargo(2));
        var one = FreightFrames.encode(first);
        var two = FreightFrames.encode(second);
        var journal = new FreightJournal(dir);
        try (var log = new FreightAdmissions(journal)) {
            log.admit(original, first.tag());
            assertTrue(log.complete(original));
            var path = onlySegment();
            byte[] before = Files.readAllBytes(path);
            log.admitWithdrawn(List.of(new FreightAdmissions.Withdrawal(second, two)));
            log.seal();
            assertEquals(2, reopen().size());
            log.restorePrefix(path, FreightFrames.START + FreightFrames.space(one), true);
            assertArrayEquals(before, Files.readAllBytes(path));
            assertEquals(Map.of(original, cargo(1)), reopen());
            assertThrows(IOException.class, () -> log.restorePrefix(path, FreightFrames.CAPACITY + 1L, true));
            assertArrayEquals(before, Files.readAllBytes(path));
            Path plain = dir.resolve("fallback.admissions");
            var bytes = FreightFrames.batch(List.of(two));
            Files.write(plain, java.nio.ByteBuffer.allocate(one.remaining() + bytes.remaining())
                    .put(one.duplicate()).put(bytes).array());
            log.restorePrefix(plain, one.remaining(), false);
            assertArrayEquals(one.array(), Files.readAllBytes(plain));
        }
    }

    @Test
    void duplicateDebitInABatchIsRefusedBeforeWritingItsFirstMember() throws Exception {
        try (var log = new FreightAdmissions(new FreightJournal(dir))) {
            var token = UUID.randomUUID();
            var rows = new ArrayList<FreightAdmissions.Withdrawal>();
            for (int i = 1; i <= 2; i++) {
                var tag = cargo(i);
                BeltDebits.stamp(tag, "minecraft:the_nether", net.minecraft.core.BlockPos.ZERO, token);
                var entry = new FreightFrames.Entry(UUID.randomUUID(), tag);
                rows.add(new FreightAdmissions.Withdrawal(entry, FreightFrames.encode(entry)));
            }
            assertThrows(IOException.class, () -> log.admitWithdrawn(rows));
            assertTrue(log.debits.empty());
        }
        assertTrue(reopen().isEmpty());
    }

    @Test
    void recoverAdmissionAndExtractionBeforeAndAfterCheckpoint() throws Exception {
        var journal = new FreightJournal(dir);
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var c = UUID.randomUUID();
        try (var log = new FreightAdmissions(journal)) {
            assertFalse(log.complete(UUID.randomUUID()));
            log.admit(a, cargo(1));
            log.admit(b, cargo(2));
            assertTrue(log.complete(a));
            var all = Map.of(a, cargo(1), b, cargo(2));
            log.seal(); // Failed world save. No receipt has been confirmed.
            assertEquals(all, reopen());
            assertTrue(log.changed());
            var save = log.seal();
            assertTrue(log.complete(b));
            log.admit(c, cargo(3));
            log.commit(save);
            assertEquals(Map.of(b, cargo(2), c, cargo(3)), reopen());
            assertTrue(log.changed());
            var second = log.seal();
            log.commit(second);
            assertFalse(log.changed());
            assertEquals(Map.of(c, cargo(3)), reopen());
            assertTrue(log.complete(c));
            var third = log.seal();
            var fourth = log.seal();
            log.commit(third);
            log.commit(fourth);
            assertTrue(reopen().isEmpty());
        }
    }

    @Test
    void legacyShortTailKeepsThePreviousFrameAndBadChecksumsAreRejected() throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        int end;
        Path path = dir.resolve(UUID.randomUUID() + ".admissions");
        try (var channel = java.nio.channels.FileChannel.open(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            FreightFrames.write(channel, FreightFrames.encode(new FreightFrames.Entry(a, cargo(1))));
            end = (int) channel.position();
            FreightFrames.write(channel, FreightFrames.encode(new FreightFrames.Entry(b, cargo(2))));
        }
        byte[] full = Files.readAllBytes(path);
        for (int n = end; n < full.length; n++) {
            Files.write(path, Arrays.copyOf(full, n));
            var seen = new ArrayList<UUID>();
            assertEquals(n == end, FreightFrames.read(path, frame -> seen.add(frame.id())));
            assertEquals(List.of(a), seen);
        }
        Files.write(path, Arrays.copyOf(full, full.length - 1));
        assertEquals(Map.of(a, cargo(1)), reopen());
        assertEquals(end, Files.size(path));
        for (int offset : new int[]{0, 5, 10, 12, 16, end - 1, full.length - 1}) {
            byte[] bad = full.clone();
            bad[offset] ^= 1;
            Files.write(path, bad);
            assertThrows(IOException.class, this::reopen);
            assertArrayEquals(bad, Files.readAllBytes(path));
        }
    }

    @Test
    void reservedSegmentRetainsTheFirstRecordAcrossAllTornOverwritePrefixes() throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        byte[] before;
        Path path;
        int offset = FreightFrames.START + FreightFrames.space(FreightFrames.encode(new FreightFrames.Entry(a, cargo(1))));
        int size = FreightFrames.encode(new FreightFrames.Entry(b, cargo(2))).remaining();
        try (var log = new FreightAdmissions(new FreightJournal(dir))) {
            log.admit(a, cargo(1));
            path = onlySegment();
            assertTrue(FreightFrames.reserved(path));
            before = Files.readAllBytes(path);
            assertEquals(FreightFrames.CAPACITY, before.length);
            log.admit(b, cargo(2));
        }
        byte[] after = Files.readAllBytes(path);
        assertEquals(before.length, after.length);
        Files.write(path, before);
        try (var channel = java.nio.channels.FileChannel.open(path, StandardOpenOption.WRITE)) {
            for (int n = 0; n <= size + Integer.BYTES; n++) {
                if (n > 0) {
                    int index = offset + n - 1;
                    assertEquals(1, channel.write(java.nio.ByteBuffer.wrap(after, index, 1), index));
                }
                var ids = new ArrayList<UUID>();
                boolean whole = FreightFrames.read(path, frame -> ids.add(frame.id()));
                assertEquals(n == 0 || n == size + Integer.BYTES, whole, "prefix " + n);
                assertEquals(n < size + Integer.BYTES ? List.of(a) : List.of(a, b), ids, "prefix " + n);
            }
        }
        System.arraycopy(before, offset + size / 2, after, offset + size / 2, after.length - offset - size / 2);
        Files.write(path, after);
        assertEquals(Map.of(a, cargo(1)), reopen());
        assertEquals(offset, Files.size(path));
        assertEquals(Map.of(a, cargo(1)), reopen());
    }

    @Test
    void everyTornBatchPrefixReplaysAllSevenOrNone() throws Exception {
        var first = new FreightFrames.Entry(UUID.randomUUID(), cargo(1));
        var rows = new ArrayList<FreightAdmissions.Withdrawal>();
        var expected = new ArrayList<UUID>();
        expected.add(first.id());
        for (int i = 2; i <= 8; i++) {
            var next = new FreightFrames.Entry(UUID.randomUUID(), cargo(i));
            var frame = FreightFrames.encode(next);
            assertTrue(FreightFrames.fitsBatch(frame));
            rows.add(new FreightAdmissions.Withdrawal(next, frame));
            expected.add(next.id());
        }
        var journal = new FreightJournal(dir);
        byte[] initial;
        int offset = FreightFrames.START + FreightFrames.space(FreightFrames.encode(first));
        int length = FreightFrames.space(FreightFrames.batch(rows.stream().map(FreightAdmissions.Withdrawal::frame).toList()));
        try (var log = new FreightAdmissions(journal)) {
            log.admit(first.id(), first.tag());
            initial = Files.readAllBytes(onlySegment());
            log.admitWithdrawn(rows);
        }
        Path path = onlySegment();
        byte[] complete = Files.readAllBytes(path);
        Files.write(path, initial);
        try (var channel = java.nio.channels.FileChannel.open(path, StandardOpenOption.WRITE)) {
            for (int n = 0; n <= length; n++) {
                if (n != 0) {
                    int index = offset + n - 1;
                    assertEquals(1, channel.write(java.nio.ByteBuffer.wrap(complete, index, 1), index));
                }
                var replay = new ArrayList<UUID>();
                boolean valid = FreightFrames.read(path, e -> replay.add(e.id()));
                assertEquals(n == 0 || n == length, valid, "prefix " + n);
                assertEquals(n == length ? expected : List.of(first.id()), replay, "prefix " + n);
            }
        }
        var bad = complete.clone();
        bad[offset + length / 2] ^= 64;
        Files.write(path, bad);
        assertThrows(IOException.class, this::reopen);
        assertArrayEquals(bad, Files.readAllBytes(path));
        Files.write(path, complete);
        try (var log = new FreightAdmissions(journal)) {
            log.recover(route::equals, new HashSet<>(), e -> {});
            assertTrue(log.complete(first.id()));
            assertTrue(log.complete(rows.get(2).entry().id()));
            log.commit(log.seal());
        }
        var kept = reopen();
        assertEquals(6, kept.size());
        for (int i = 0; i < rows.size(); i++) {
            assertEquals(i == 2 ? null : cargo(i + 2), kept.get(rows.get(i).entry().id()));
        }
    }

    @Test
    void onlyAuthenticUnusedSpaceIsIgnoredAndDamageIsPreserved() throws Exception {
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var c = UUID.randomUUID();
        int size = FreightFrames.space(FreightFrames.encode(new FreightFrames.Entry(a, cargo(1))));
        int second = FreightFrames.START + size;
        int tail = second + size * 2;
        try (var log = new FreightAdmissions(new FreightJournal(dir))) {
            log.admit(a, cargo(1));
            log.admit(b, cargo(2));
            log.admit(c, cargo(3));
        }
        Path path = onlySegment();
        byte[] full = Files.readAllBytes(path);
        var corrupt = new ArrayList<byte[]>();
        for (int index : new int[]{0, 5, 9, 14, 16, second, second + 8, second + 12, second + 17, second + size - 2,
                tail - 5, tail - 1, tail, tail + 3, tail + 4096, full.length - 1}) {
            var bad = full.clone();
            bad[index] ^= 1;
            corrupt.add(bad);
        }
        var hole = full.clone();
        Arrays.fill(hole, second, second + size, full[full.length - 1]);
        corrupt.add(hole);
        for (int start : new int[]{0, second, tail - 10, tail}) {
            var bad = full.clone();
            Arrays.fill(bad, start, bad.length, (byte) 0);
            corrupt.add(bad);
        }
        for (int end : new int[]{0, 15, second, tail - 8, tail, full.length - 1}) {
            corrupt.add(Arrays.copyOf(full, end));
        }
        for (var bad : corrupt) {
            Files.write(path, bad);
            assertThrows(IOException.class, this::reopen);
            assertArrayEquals(bad, Files.readAllBytes(path));
        }
        Files.write(path, full);
        assertEquals(Map.of(a, cargo(1), b, cargo(2), c, cargo(3)), reopen());
    }

    @Test
    void exactFitRolloverUnreservedLargeRecordsAndCheckpointCompaction() throws Exception {
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var c = UUID.randomUUID();
        var d = UUID.randomUUID();
        var large = cargo(2);
        large.putByteArray("extra", new byte[0]);
        int left = FreightFrames.CAPACITY - FreightFrames.START
                - FreightFrames.space(FreightFrames.encode(new FreightFrames.Entry(a, cargo(1))))
                - FreightFrames.space(FreightFrames.encode(new FreightFrames.Entry(b, large)));
        large.putByteArray("extra", new byte[left]);
        var larger = cargo(3);
        larger.putByteArray("extra", new byte[FreightFrames.CAPACITY]);
        try (var log = new FreightAdmissions(new FreightJournal(dir))) {
            log.admit(a, cargo(1));
            log.admit(b, large);
            assertEquals(FreightFrames.CAPACITY, Files.size(onlySegment()));
            log.admit(c, larger);
            log.admit(d, cargo(4));
            assertEquals(Map.of(a, cargo(1), b, large, c, larger, d, cargo(4)), reopen());
            assertTrue(log.complete(b));
            assertTrue(log.complete(c));
            log.commit(log.seal());
        }
        assertEquals(Map.of(a, cargo(1), d, cargo(4)), reopen());
        try (var paths = Files.list(dir)) {
            var segments = paths.toList();
            assertEquals(2, segments.size());
            assertTrue(segments.stream().allMatch(FreightFrames::reserved));
            assertTrue(Files.size(segments.get(0)) < 512 || Files.size(segments.get(1)) < 512);
        }
    }

    @Test
    void duplicateIdsAreRefusedBeforeModifyingTheLog() throws Exception {
        UUID id = UUID.randomUUID();
        try (var log = new FreightAdmissions(new FreightJournal(dir))) {
            log.admit(id, cargo(1));
            assertThrows(IOException.class, () -> log.admit(id, cargo(2)));
        }
        assertEquals(Map.of(id, cargo(1)), reopen());
    }

    @Test
    void stoppingExportsOnlyPendingAndReopeningMidExportNeverDuplicates() throws Exception {
        FreightJournal journal = new FreightJournal(dir);
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        Path path;
        byte[] interrupted;
        try (var log = new FreightAdmissions(journal)) {
            log.admit(a, cargo(1));
            log.admit(b, cargo(2));
            log.admit(c, cargo(3));
            log.complete(c);
            path = onlySegment();
            interrupted = Files.readAllBytes(path);
            log.exportOnStop();
        }
        assertFalse(Files.exists(path));
        assertFalse(Files.exists(journal.file(c, "parcel")));
        assertEquals(cargo(1), NbtIo.read(journal.file(a, "parcel")));
        assertEquals(cargo(2), NbtIo.read(journal.file(b, "parcel")));
        Files.write(path, interrupted);
        var legacy = new HashSet<>(Set.of(a, b));
        try (var log = new FreightAdmissions(journal)) {
            var seen = new ArrayList<UUID>();
            log.recover(route::equals, legacy, entry -> seen.add(entry.id()));
            assertEquals(List.of(c), seen);
        }
        assertEquals(Map.of(c, cargo(3)), reopen());
    }

    @Test
    void orphanPromotionIsDurableAndAdminRemovalDoesNotResurrectIt() throws Exception {
        FreightJournal journal = new FreightJournal(dir);
        var id = UUID.randomUUID();
        try (var log = new FreightAdmissions(journal)) {
            log.admit(id, cargo(42));
        }
        var legacy = new HashSet<UUID>();
        try (var log = new FreightAdmissions(journal)) {
            log.recover(routeId -> false, legacy, entry -> fail("orphan should be an individual record"));
        }
        assertEquals(Set.of(id), legacy);
        assertEquals(cargo(42), NbtIo.read(journal.file(id, "parcel")));
        journal.remove(id, "parcel");
        assertTrue(reopen().isEmpty());
    }

    @Test
    void concurrentAdmissionsAndReceiptsStayExactlyOnceAcrossSegments() throws Exception {
        var expected = new ConcurrentHashMap<UUID, CompoundTag>();
        try (var log = new FreightAdmissions(new FreightJournal(dir));
             var pool = Executors.newFixedThreadPool(8)) {
            var start = new CountDownLatch(1);
            var futures = new ArrayList<Future<?>>();
            for (int i = 0; i < 8; i++) {
                int worker = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    for (int j = 1; j <= 48; j++) {
                        var id = UUID.randomUUID();
                        var data = cargo(worker * 48 + j);
                        log.admit(id, data);
                        if ((j & 1) == 0) {
                            assertTrue(log.complete(id));
                        } else {
                            expected.put(id, data);
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (int i = 0; i < 4; i++) {
                log.commit(log.seal());
            }
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
            log.commit(log.seal());
        }
        assertEquals(192, expected.size());
        assertEquals(expected, reopen());
    }

    @Test
    void failedCreateDoesNotConfirmAnyRequest() throws Exception {
        var log = new FreightAdmissions(new FreightJournal(dir.resolve("files")));
        Files.delete(dir.resolve("files"));
        Files.createFile(dir.resolve("files"));
        try (log) {
            var id = UUID.randomUUID();
            assertThrows(IOException.class, () -> log.admit(id, cargo(1)));
            assertThrows(IOException.class, () -> log.admit(UUID.randomUUID(), cargo(2)));
            assertFalse(log.complete(id));
        }
    }

    @Test
    void staleCheckpointCannotResurrectAnAlreadyConfirmedBatch() throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        try (var log = new FreightAdmissions(new FreightJournal(dir))) {
            log.admit(a, cargo(1));
            log.admit(b, cargo(2));
            log.complete(a);
            var older = log.seal();
            log.complete(b);
            var newer = log.seal();
            log.commit(newer);
            log.commit(older);
        }
        assertTrue(reopen().isEmpty());
    }

    @Test
    void interruptedExportWithDifferentContentsIsNeverSilentlyAccepted() throws Exception {
        UUID a = UUID.randomUUID();
        var journal = new FreightJournal(dir);
        try (var log = new FreightAdmissions(journal)) {
            log.admit(a, cargo(1));
        }
        var bytes = Files.readAllBytes(onlySegment());
        journal.write(a, "parcel", cargo(2));
        try (var log = new FreightAdmissions(journal)) {
            assertThrows(IOException.class, () ->
                log.recover(route::equals, Set.of(a), entry -> fail("ambiguous")));
        }
        assertArrayEquals(bytes, Files.readAllBytes(onlySegment()));
        assertEquals(cargo(2), NbtIo.read(journal.file(a, "parcel")));
    }

    @Test
    void oversizedModdedStacksStillUseIndividualEscrowFiles() throws Exception {
        var journal = new FreightJournal(dir);
        UUID id = UUID.randomUUID();
        var data = cargo(12);
        data.putByteArray("modded", new byte[8 * 1024 * 1024]);
        try (var log = new FreightAdmissions(journal)) {
            log.admit(id, data);
            assertFalse(log.complete(id));
            assertEquals(data, NbtIo.read(journal.file(id, "parcel")));
        }
        assertTrue(reopen().isEmpty());
    }

    @Test
    void failedCompactionLeavesDirtyImagesRetriableAndOldImagesCannotUndoExport() throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        var path = dir.resolve("journal");
        var journal = new FreightJournal(path);
        try (var log = new FreightAdmissions(journal)) {
            log.admit(a, cargo(1));
            log.admit(b, cargo(2));
            assertTrue(log.complete(a));
            var save = log.seal();
            var offline = Files.move(path, dir.resolve("offline"));
            try {
                assertThrows(IOException.class, () -> log.commit(save));
                assertTrue(log.changed());
            } finally {
                Files.move(offline, path);
            }
            log.commit(save);
            assertFalse(log.changed());
            log.admit(c, cargo(3));
            assertTrue(log.complete(b));
            var old = log.seal();
            log.exportOnStop();
            log.commit(old);
            log.exportOnStop();
            assertEquals(cargo(3), NbtIo.read(journal.file(c, "parcel")));
            try (var files = Files.list(path)) {
                assertEquals(List.of(journal.file(c, "parcel")), files.toList());
            }
        }
    }

    @Test
    void lateCheckpointWithLiveEntriesCannotRecreateAnExportedSegment() throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        var journal = new FreightJournal(dir);
        try (var log = new FreightAdmissions(journal)) {
            log.admit(a, cargo(1));
            log.admit(b, cargo(2));
            assertTrue(log.complete(a));
            var save = log.seal();
            log.exportOnStop();
            log.commit(save);
            assertEquals(cargo(2), NbtIo.read(journal.file(b, "parcel")));
            assertTrue(reopen().isEmpty());
        }
    }

    @Test
    void mixingOldAndReservedSegmentsDoesNotAcceptZeroPaddingOnLegacyFiles() throws Exception {
        var journal = new FreightJournal(dir);
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        var legacy = journal.file(UUID.randomUUID(), "admissions");
        var raw = FreightFrames.encode(new FreightFrames.Entry(a, cargo(1))).array();
        Files.write(legacy, raw);
        try (var log = new FreightAdmissions(journal)) {
            log.admit(b, cargo(2));
        }
        assertEquals(Map.of(a, cargo(1), b, cargo(2)), reopen());
        byte[] withZeros = Arrays.copyOf(raw, raw.length + 64);
        Files.write(legacy, withZeros);
        assertThrows(IOException.class, this::reopen);
        assertArrayEquals(withZeros, Files.readAllBytes(legacy));
    }

    @Test
    void failedSegmentWriteRefusesFurtherAdmissions() throws Exception {
        var first = UUID.randomUUID();
        var failed = UUID.randomUUID();
        try (var log = new FreightAdmissions(new FreightJournal(dir))) {
            log.admit(first, cargo(1));
            var channel = FreightAdmissions.class.getDeclaredField("channel");
            channel.setAccessible(true);
            ((java.nio.channels.FileChannel)channel.get(log)).close();
            assertThrows(IOException.class, () -> log.admit(failed, cargo(2)));
            assertFalse(log.complete(failed));
            assertThrows(IOException.class, () -> log.admit(UUID.randomUUID(), cargo(3)));
        }
        assertEquals(Map.of(first, cargo(1)), reopen());
    }
}
