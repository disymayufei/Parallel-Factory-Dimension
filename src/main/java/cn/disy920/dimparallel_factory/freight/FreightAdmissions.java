package cn.disy920.dimparallel_factory.freight;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import cn.disy920.dimparallel_factory.freight.FreightFrames.Entry;

/**
 * Write-ahead escrow for new terminal parcels. Both an admission and an unconfirmed
 * output receipt are retried on crash. Keep the admission until a successful world
 * checkpoint has covered the extraction. Do not perform disk I/O under the live lock.
 */
final class FreightAdmissions implements AutoCloseable {
    private static final int GROUP_LIMIT = 64;
    private final FreightJournal journal;
    final BeltDebits debits = new BeltDebits();
    // A late writer must not repeatedly barge in front of callers already made durable.
    private final ReentrantLock append = new ReentrantLock(true);
    private final Queue<Request> requests = new ConcurrentLinkedQueue<>();
    private final Map<UUID, Segment> live = new HashMap<>();
    private final Set<Segment> dirty = new HashSet<>();
    private Segment current;
    private FileChannel channel;
    private boolean reserve = true;
    private volatile boolean closed;
    private boolean stopExported;

    private static final class Segment {
        final Path path;
        final Map<UUID, Entry> entries = new LinkedHashMap<>();
        final Set<UUID> transports = new HashSet<>();
        long revision;
        long committed;

        Segment(Path path) { this.path = path; }
    }

    private static final class Request {
        final Entry entry;
        final ByteBuffer frame;
        boolean committed;

        Request(Entry entry, ByteBuffer frame) {
            this.entry = entry;
            this.frame = frame;
        }
    }

    FreightAdmissions(FreightJournal journal) {
        this.journal = journal;
    }

    /** Resolve interrupted exports before any legacy receipt is cleaned or offered for recovery. */
    void recover(Predicate<UUID> routeExists, Set<UUID> legacy, FreightFrames.Loader accept) throws IOException {
        try (var files = Files.newDirectoryStream(journal.directory, "*.admissions")) {
            for (var path : files) {
                var segment = new Segment(path);
                boolean[] exported = {false};
                boolean complete = FreightFrames.read(path, entry -> {
                    var tag = entry.tag();
                    if (!tag.hasUUID("route") || !tag.hasUUID("session") || !tag.hasUUID("owner")
                            || tag.getLong("sequence") <= 0 || tag.getBoolean("outgoing")) {
                        throw new IOException("Invalid freight admission " + entry.id());
                    }
                    if (legacy.contains(entry.id())) {
                        if (!tag.equals(net.minecraft.nbt.NbtIo.read(journal.file(entry.id(), "parcel")))) {
                            throw new IOException("Conflicting freight export " + entry.id());
                        }
                        exported[0] = true;
                    } else if (!routeExists.test(tag.getUUID("route")) && !tag.contains(BeltDebits.SOURCE)) {
                        // Admin recovery removes an individual file, so promote orphaned escrow first.
                        journal.write(entry.id(), "parcel", tag);
                        legacy.add(entry.id());
                        exported[0] = true;
                    } else {
                        register(segment, entry);
                        // Do not turn an unresolved source receipt into an admin-claimable orphan.
                        if (routeExists.test(tag.getUUID("route"))) {
                            accept.accept(entry);
                        }
                    }
                });
                if (exported[0] || !complete || segment.entries.isEmpty()) {
                    replace(path, segment.entries.values());
                    FreightJournal.syncDirectory(journal.directory);
                }
            }
        }
    }

    private void register(Segment segment, Entry entry) throws IOException {
        if (live.putIfAbsent(entry.id(), segment) != null) {
            throw new IOException("Duplicate freight admission " + entry.id());
        }
        segment.entries.put(entry.id(), entry);
        if (entry.tag().contains(BeltDebits.SOURCE)) {
            segment.transports.add(debits.watch(entry.tag()));
        }
    }

    void admit(UUID id, CompoundTag tag) throws IOException {
        if (closed) {
            throw new IOException("Freight log is closed");
        }
        var entry = new Entry(id, tag);
        ByteBuffer frame = FreightFrames.encode(entry);
        var request = new Request(entry, frame);
        if (frame != null) {
            requests.add(request);
        }
        // No timer. Only group callers already waiting for the same file.
        append.lock();
        try {
            while (!request.committed) {
                if (closed) {
                    requests.remove(request);
                    throw new IOException("Freight log is closed");
                }
                try {
                    if (frame == null) {
                        // Oversized parcels must not race close/export or a failed group.
                        journal.write(id, "parcel", tag);
                        return;
                    }
                    writeGroup();
                } catch (IOException | RuntimeException error) {
                    closed = true;
                    requests.clear();
                    throw error;
                }
            }
        } finally {
            append.unlock();
        }
    }

    private void writeGroup() throws IOException {
        var group = new ArrayList<Request>(4);
        var ids = new HashSet<UUID>();
        int bytes = collect(group, ids, Integer.MAX_VALUE);
        appendFrames(group, ids, bytes, true);
        synchronized (live) {
            for (Request request : group) {
                register(current, request.entry);
                request.committed = true;
            }
        }
    }

    record Withdrawal(Entry entry, ByteBuffer frame) {}

    // A belt group is indivisible. Never enqueue its members on the ordinary 64-request
    // queue or publish them individually. The caller owns the actual withdrawn stacks.
    void admitWithdrawn(List<Withdrawal> rows) throws IOException {
        var batch = FreightFrames.batch(rows.stream().map(Withdrawal::frame).toList());
        append.lock();
        try {
            if (closed) {
                throw new IOException("Freight log is closed");
            }
            var ids = new HashSet<UUID>();
            var guards = new ArrayList<BeltDebits.Prepared>();
            var tokens = new HashSet<UUID>();
            for (var row : rows) {
                if (row.entry.tag().contains(BeltDebits.SOURCE)) {
                    var guard = debits.prepare(row.entry.tag());
                    if (!tokens.add(guard.claim().token())) {
                        throw new IOException("Duplicate transport in freight batch");
                    }
                    guards.add(guard);
                }
            }
            synchronized (live) {
                for (var row : rows) {
                    if (live.containsKey(row.entry.id()) || !ids.add(row.entry.id())) {
                        throw new IOException("Duplicate belt admission " + row.entry.id());
                    }
                }
            }
            var request = new Request(rows.getFirst().entry, batch);
            appendFrames(List.of(request), ids, FreightFrames.space(batch), false);
            guards.forEach(debits::publish);
            synchronized (live) {
                current.transports.addAll(tokens);
                for (var row : rows) {
                    live.put(row.entry.id(), current);
                    current.entries.put(row.entry.id(), row.entry);
                }
            }
        } catch (IOException | RuntimeException failure) {
            closed = true;
            requests.clear();
            throw failure;
        } finally {
            append.unlock();
        }
    }

    private void appendFrames(List<Request> group, Set<UUID> ids, int bytes, boolean join) throws IOException {
        boolean bounded = reserve && bytes <= FreightFrames.CAPACITY - FreightFrames.START;
        long start = channel == null ? 0 : channel.position();
        if (current != null && (FreightFrames.reserved(current.path) != bounded
                || (bounded && start + bytes > FreightFrames.CAPACITY))) {
            finishSegment();
        }
        if (current == null) {
            startSegment(group, bounded, bytes);
        } else {
            appendGroup(group, ids, bounded, bytes, start, join);
        }
    }

    // Only the append lock holder consumes requests. Leave a record for the
    // next group if it cannot fit completely before the end of this extent.
    private int collect(List<Request> group, Set<UUID> ids, long room) throws IOException {
        int bytes = 0;
        synchronized (live) {
            while (group.size() < GROUP_LIMIT) {
                var next = requests.peek();
                if (next == null || bytes + FreightFrames.space(next.frame) > room) {
                    break;
                }
                if (live.containsKey(next.entry.id()) || !ids.add(next.entry.id())) {
                    throw new IOException("Duplicate freight admission " + next.entry.id());
                }
                bytes += FreightFrames.space(next.frame);
                group.add(requests.remove());
            }
        }
        return bytes;
    }

    // Stage the new extent out of the recovery glob. Its first full force covers the
    // allocation, metadata and first group; the directory must be durable as well.
    private void startSegment(List<Request> group, boolean bounded, int bytes) throws IOException {
        Path temp = Files.createTempFile(journal.directory, "admit-", ".tmp");
        boolean published = false;
        try {
            long end;
            try (var output = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                if (bounded) {
                    try {
                        FreightFrames.reserve(output, bytes);
                    } catch (IOException allocation) {
                        if (!output.isOpen()) {
                            throw allocation;
                        }
                        // Only unused padding was attempted. Never retry a parcel write
                        // or a failed force via a second path.
                        output.truncate(0);
                        reserve = false;
                        bounded = false;
                        com.mojang.logging.LogUtils.getLogger().warn(
                                "Freight preallocation unavailable, using synchronous appends.", allocation);
                    }
                }
                output.position(bounded ? FreightFrames.START : 0);
                write(output, group, bounded, bytes);
                end = output.position();
                output.force(true);
            }
            var path = journal.file(UUID.randomUUID(), bounded ? FreightFrames.RESERVED : "admissions");
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE);
            published = true;
            try {
                FreightJournal.syncDirectory(journal.directory);
                channel = FileChannel.open(path, StandardOpenOption.WRITE);
                channel.position(end);
                current = new Segment(path);
            } catch (IOException | RuntimeException failure) {
                try {
                    finishSegment();
                } catch (IOException | RuntimeException close) {
                    failure.addSuppressed(close);
                }
                try {
                    Files.delete(path);
                    FreightJournal.syncDirectory(journal.directory);
                } catch (IOException | RuntimeException cleanup) {
                    failure.addSuppressed(cleanup);
                    try {
                        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
                            Files.move(path, temp, StandardCopyOption.ATOMIC_MOVE);
                        }
                        FreightJournal.syncDirectory(journal.directory);
                    } catch (IOException | RuntimeException rollback) {
                        failure.addSuppressed(rollback);
                    }
                }
                throw failure;
            }
        } finally {
            if (!published) {
                Files.deleteIfExists(temp);
            }
        }
    }

    private void appendGroup(List<Request> group, Set<UUID> ids, boolean bounded, int bytes, long start, boolean join)
            throws IOException {
        if (channel.size() != (bounded ? FreightFrames.CAPACITY : start)) {
            throw new IOException("Freight segment size changed during use: " + current.path);
        }
        try {
            write(channel, group, bounded, bytes);
            // Callers already queued during the write can share its force. Never
            // wait for more work, and keep the same bound even under contention.
            while (join && bounded && group.size() < GROUP_LIMIT && !requests.isEmpty()) {
                int from = group.size();
                int extra = collect(group, ids, FreightFrames.CAPACITY - start - bytes);
                if (extra == 0) {
                    break;
                }
                bytes += extra;
                write(channel, group.subList(from, group.size()), true, extra);
            }
            // Data-only sync is safe exclusively within an already synced extent.
            channel.force(!bounded);
        } catch (IOException | RuntimeException failure) {
            // A failed force may still leave a readable group in the page cache.
            // Restore the unacknowledged range before pausing further admissions.
            // An interrupt during write/force closes the original channel. Repair via
            // a fresh handle while still holding append, then restore interrupt status.
            boolean interrupted = Thread.interrupted();
            try (var repair = FileChannel.open(current.path, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                if (bounded) {
                    repair.position(start);
                    FreightFrames.write(repair, FreightFrames.padding(bytes));
                } else {
                    repair.truncate(start);
                }
                repair.force(true);
            } catch (IOException | RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
                if (!join) {
                    // A failed force can leave the entire batch readable. If even
                    // the in-place repair failed, replace the segment with its
                    // original byte prefix. The live map omits already extracted
                    // orders which still have to survive a crash before checkpoint.
                    try {
                        restorePrefix(current.path, start, bounded);
                    } catch (IOException | RuntimeException replacement) {
                        failure.addSuppressed(replacement);
                    }
                }
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            throw failure;
        }
    }

    void restorePrefix(Path path, long start, boolean bounded) throws IOException {
        Path temp = Files.createTempFile(journal.directory, "repair-", ".tmp");
        try {
            try (var input = FileChannel.open(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
                 var output = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                if (input.size() < start || (bounded && input.size() != FreightFrames.CAPACITY)) {
                    throw new IOException("Cannot restore changed freight extent " + path);
                }
                var buffer = ByteBuffer.allocate(16 * 1024);
                while (input.position() < start) {
                    buffer.clear().limit((int)Math.min(buffer.capacity(), start - input.position()));
                    if (input.read(buffer) <= 0) {
                        throw new IOException("Short freight prefix " + path);
                    }
                    FreightFrames.write(output, buffer.flip());
                }
                if (bounded) {
                    FreightFrames.write(output, FreightFrames.padding(FreightFrames.CAPACITY - Math.toIntExact(start)));
                }
                output.force(true);
            }
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            FreightJournal.syncDirectory(journal.directory);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void write(FileChannel output, List<Request> group, boolean bounded, int bytes) throws IOException {
        if (bounded) {
            var batch = ByteBuffer.allocate(bytes);
            for (Request request : group) {
                FreightFrames.put(batch, request.frame);
            }
            FreightFrames.write(output, batch.flip());
        } else {
            for (Request request : group) {
                FreightFrames.write(output, request.frame);
            }
        }
    }

    /** Returns false for legacy parcels which still need their individual output receipt. */
    boolean complete(UUID id) {
        synchronized (live) {
            var segment = live.remove(id);
            if (segment == null) {
                return false;
            }
            segment.entries.remove(id);
            segment.revision++;
            dirty.add(segment);
            return true;
        }
    }

    boolean changed() {
        synchronized (live) {
            return !dirty.isEmpty();
        }
    }

    private record Image(Segment segment, long revision, List<Entry> entries) {}

    static final class Checkpoint {
        private final List<Image> images = new ArrayList<>();
    }

    /** Called after joining workers. A failed world save must not consume any dirty state. */
    Checkpoint seal() throws IOException {
        append.lock();
        try {
            finishSegment();
            var checkpoint = new Checkpoint();
            synchronized (live) {
                for (var segment : dirty) {
                    checkpoint.images.add(new Image(segment, segment.revision, List.copyOf(segment.entries.values())));
                }
            }
            return checkpoint;
        } finally {
            append.unlock();
        }
    }

    /** Successful world saves are applied in order on the existing receipt writer. */
    synchronized void commit(Checkpoint checkpoint) throws IOException {
        if (stopExported) {
            return;
        }
        var applied = new ArrayList<Image>();
        for (var image : checkpoint.images) {
            if (image.revision <= image.segment.committed || debits.waiting(image.segment.transports)) {
                continue;
            }
            replace(image.segment.path, image.entries);
            applied.add(image);
        }
        if (applied.isEmpty()) {
            return;
        }
        // Rollover can produce many files for one save. All replacements have been
        // forced individually. One directory sync covers all renames and removals.
        FreightJournal.syncDirectory(journal.directory);
        synchronized (live) {
            for (var image : applied) {
                image.segment.committed = image.revision;
                if (image.segment.revision == image.revision) {
                    dirty.remove(image.segment);
                }
            }
        }
    }

    private void replace(Path path, Collection<Entry> entries) throws IOException {
        if (entries.isEmpty()) {
            Files.deleteIfExists(path);
        } else {
            Path temp = Files.createTempFile(journal.directory, "compact-", ".tmp");
            try {
                try (var output = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                    FreightFrames.compact(output, path, entries);
                    output.force(true);
                }
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temp);
            }
        }
    }

    /** After a normal world shutdown, leave only legacy files so rollback remains possible. */
    synchronized void exportOnStop() throws IOException {
        if (stopExported) {
            return;
        }
        close();
        Set<Segment> segments;
        synchronized (live) {
            segments = new HashSet<>(dirty);
            segments.addAll(live.values());
        }
        for (Segment segment : segments) {
            if (debits.waiting(segment.transports)) {
                com.mojang.logging.LogUtils.getLogger().warn(
                        "Retaining freight journal until its belt chunk is saved. Recover with fix24 or newer: {}", segment.path);
                continue;
            }
            for (Entry entry : segment.entries.values()) {
                journal.write(entry.id(), "parcel", entry.tag());
            }
            Files.deleteIfExists(segment.path);
        }
        if (!segments.isEmpty()) {
            FreightJournal.syncDirectory(journal.directory);
        }
        stopExported = true;
    }

    @Override
    public void close() throws IOException {
        append.lock();
        try {
            closed = true;
            finishSegment();
        } finally {
            append.unlock();
        }
    }

    private void finishSegment() throws IOException {
        if (channel != null) {
            channel.close();
            channel = null;
            current = null;
        }
    }
}
