package cn.disy920.dimparallel_factory.freight;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

/** Each accepted Create order owns one atomic file, independent of chunk saves. */
public final class CreateOrderJournal {
    private final FreightJournal files;
    private final Map<UUID, CompoundTag> orders = new LinkedHashMap<>();
    private static final Set<String> FINAL = Set.of("packed", "partial", "short", "closed");
    private final Path archive;
    private long sequence;
    private final Map<String, UUID> activeGauges = new HashMap<>();
    // Only fresh, ownerless redstone edges may wait briefly in memory before any extraction.
    private final Map<UUID, Long> staged = new LinkedHashMap<>();
    private final int stagingLimit;
    private final Map<UUID, Object> transitionLocks = new HashMap<>();
    private final Object inboxWriter = new Object();

    public CreateOrderJournal(Path directory) throws IOException {
        this(directory, 16);
    }

    public CreateOrderJournal(Path directory, int stagingLimit) throws IOException {
        this.stagingLimit = Math.clamp(stagingLimit, 0, 16);
        files = new FreightJournal(directory);
        archive = Files.createDirectories(directory.resolve("archive"));
        List<CompoundTag> restored = new ArrayList<>();
        try (var entries = Files.newDirectoryStream(directory, "*.order")) {
            for (Path path : entries) {
                var tag = NbtIo.read(path);
                if (tag == null || !tag.hasUUID("id") || !path.equals(files.file(tag.getUUID("id"), "order"))) {
                    throw new IOException("Invalid Create order file " + path);
                }
                restored.add(tag);
            }
        }
        restored.sort(Comparator.comparingLong((CompoundTag tag) -> tag.getLong("sequence"))
            .thenComparingLong(tag -> tag.getLong("time")).thenComparing(tag -> tag.getUUID("id")));
        for (var tag : restored) {
            UUID id = tag.getUUID("id");
            sequence = Math.max(sequence, tag.getLong("sequence"));
            orders.put(id, tag);
            if (tag.hasUUID("owner")) { index(tag); }
            String state = tag.getString("state");
            if (tag.contains("gauge") && state.equals("checkpoint")) {
                activeGauges.put(tag.getString("gauge"), id);
            }
            switch (tag.getString("state")) {
                case "queued" -> {
                    if (tag.contains("gauge") || tag.contains("contents")) {
                        transition(id, "review", "待处理订单含有异常的出包记录，请核对", null);
                    }
                }
                case "checkpoint" -> { }
                case "packing" -> transition(id, "review", "打包时服务中断，请核对库存和包裹", null);
                case "short", "packed", "partial", "closed" -> archive(id);
                case "review" -> { }
                default -> throw new IOException("Unknown Create order state for " + id);
            }
        }
    }

    private synchronized long nextSequence() { return ++sequence; }

    public UUID enqueue(CompoundTag data) throws IOException {
        return enqueue(data, false, 0);
    }

    public UUID enqueuePulse(CompoundTag data, long tick) throws IOException {
        if (!data.getBoolean("redstone") || data.contains("owner") || data.contains("gauge") || data.contains("contents")) {
            throw new IllegalArgumentException("Only a new redstone pulse can be staged");
        }
        return enqueue(data, true, tick);
    }

    private UUID enqueue(CompoundTag data, boolean stage, long tick) throws IOException {
        UUID id = UUID.randomUUID();
        var entry = data.copy();
        entry.putUUID("id", id);
        entry.putLong("time", System.currentTimeMillis());
        entry.putLong("sequence", nextSequence());
        entry.putString("state", "queued");
        if (stage) {
            synchronized (this) {
                if (staged.size() < stagingLimit) {
                    staged.put(id, tick);
                    orders.put(id, entry);
                    return id;
                }
            }
        }
        files.write(id, "order", entry);
        synchronized (this) { orders.put(id, entry); }
        if (entry.hasUUID("owner")) {
            synchronized (inboxWriter) { index(entry); }
        }
        return id;
    }

    /** Serialize expiry against packing. A late queued write must never replace a packing fence. */
    public void persistPulses(long through) throws IOException {
        List<UUID> expired;
        synchronized (this) {
            expired = staged.entrySet().stream().filter(e -> e.getValue() <= through).map(Map.Entry::getKey).toList();
        }
        for (UUID id : expired) {
            Object lock;
            synchronized (this) {
                if (!staged.containsKey(id)) { continue; }
                lock = transitionLocks.computeIfAbsent(id, ignored -> new Object());
            }
            synchronized (lock) {
                CompoundTag entry;
                synchronized (this) {
                    if (!staged.containsKey(id)) { continue; }
                    entry = orders.get(id);
                }
                files.write(id, "order", entry);
                synchronized (this) { staged.remove(id); }
            }
        }
    }

    public UUID beginGauge(CompoundTag input) throws IOException {
        String gauge = input.getString("gauge");
        UUID id = UUID.randomUUID();
        synchronized (this) {
            if (activeGauges.putIfAbsent(gauge, id) != null) { throw new IllegalStateException("Gauge order in progress"); }
        }
        var entry = input.copy();
        entry.putUUID("id", id);
        entry.putLong("time", System.currentTimeMillis());
        entry.putLong("sequence", nextSequence());
        entry.putString("state", "packing");
        try {
            files.write(id, "order", entry);
        } catch (IOException | RuntimeException failure) {
            synchronized (this) { activeGauges.remove(gauge, id); }
            throw failure;
        }
        synchronized (this) { orders.put(id, entry); }
        return id;
    }

    private Path archived(UUID id) { return archive.resolve(id.toString().substring(0, 2)).resolve(id + ".order"); }

    private void archive(UUID id) throws IOException {
        Path dest = archived(id);
        if (Files.notExists(dest.getParent())) {
            Files.createDirectories(dest.getParent());
            FreightJournal.syncDirectory(archive);
        }
        Files.move(files.file(id, "order"), dest, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        FreightJournal.syncDirectory(dest.getParent());
        FreightJournal.syncDirectory(files.directory);
        synchronized (this) { orders.remove(id); }
    }

    private List<UUID> inbox(UUID owner) throws IOException {
        Path path = files.file(owner, "inbox");
        var ids = new ArrayList<UUID>();
        if (Files.exists(path)) {
            var data = NbtIo.read(path);
            if (data == null) { throw new IOException("Unreadable logistics inbox " + owner); }
            for (var tag : data.getList("orders", net.minecraft.nbt.Tag.TAG_STRING)) {
                ids.add(UUID.fromString(tag.getAsString()));
            }
        }
        return ids;
    }

    private void index(CompoundTag entry) throws IOException {
        UUID owner = entry.getUUID("owner");
        UUID id = entry.getUUID("id");
        var ids = inbox(owner);
        if (ids.contains(id)) { return; }
        ids.add(id);
        // A restart may discover an old pending order after newer archived receipts.
        ids.sort(Comparator.comparingLong((UUID key) -> get(key).getLong("time"))
            .thenComparingLong(key -> get(key).getLong("sequence")).reversed());
        var list = new net.minecraft.nbt.ListTag();
        ids.stream().limit(10).forEach(key -> list.add(net.minecraft.nbt.StringTag.valueOf(key.toString())));
        var data = new CompoundTag();
        data.put("orders", list);
        files.write(owner, "inbox", data);
    }

    public synchronized boolean blockedGauge(String key) { return activeGauges.containsKey(key); }
    public synchronized Set<String> blockedGauges() { return Set.copyOf(activeGauges.keySet()); }
    public synchronized List<CompoundTag> pendingCheckpoints() {
        return orders.values().stream().filter(order -> "checkpoint".equals(order.getString("state")))
            .map(CompoundTag::copy).toList();
    }
    /** Recovery only. The server owns the live scheduler and never polls the disk writer. */
    public synchronized List<CompoundTag> pendingOrders() {
        return orders.values().stream()
            .filter(o -> "queued".equals(o.getString("state")) || "checkpoint".equals(o.getString("state")))
            .map(CompoundTag::copy).toList();
    }
    public synchronized CompoundTag get(UUID id) {
        var tag = orders.get(id);
        if (tag != null) { return tag.copy(); }
        try {
            // During recovery other root records may not have been indexed yet.
            var root = files.file(id, "order");
            var path = Files.exists(root) ? root : archived(id);
            return Files.exists(path) ? NbtIo.read(path) : null;
        } catch (IOException error) { throw new java.io.UncheckedIOException(error); }
    }

    public synchronized List<CompoundTag> recent(UUID owner, boolean reviewOnly) {
        if (!reviewOnly) {
            try { return inbox(owner).stream().map(this::get).filter(Objects::nonNull).toList(); }
            catch (IOException error) { throw new java.io.UncheckedIOException(error); }
        }
        return orders.values().stream()
            .filter(t -> t.getString("state").equals("review"))
            .sorted(Comparator.comparingLong((CompoundTag tag) -> tag.getLong("time")).reversed())
            .limit(10).map(CompoundTag::copy).toList();
    }

    public void transition(UUID id, String next, String detail, CompoundTag counts) throws IOException {
        Object lock;
        synchronized (this) {
            if (!orders.containsKey(id)) { throw new IOException("Unknown active order " + id); }
            lock = transitionLocks.computeIfAbsent(id, ignored -> new Object());
        }
        synchronized (lock) {
            writeTransition(id, next, detail, counts);
        }
    }

    private void writeTransition(UUID id, String next, String detail, CompoundTag counts) throws IOException {
        CompoundTag entry;
        synchronized (this) {
            var previous = orders.get(id);
            if (previous == null) { throw new IOException("Order already archived " + id); }
            boolean valid = switch (previous.getString("state")) {
                case "queued" -> next.equals("packing") || next.equals("short") || next.equals("review");
                case "packing" -> next.equals("checkpoint") || next.equals("review") || FINAL.contains(next);
                case "checkpoint" -> next.equals("packed") || next.equals("partial") || next.equals("review");
                case "review" -> next.equals("closed");
                default -> false;
            };
            if (!valid) { throw new IOException("Invalid order transition " + previous.getString("state") + " -> " + next); }
            entry = previous.copy();
        }
        entry.putString("state", next);
        entry.putString("detail", detail);
        if (counts != null) {
            entry.put("contents", counts);
        }
        files.write(id, "order", entry);
        synchronized (this) { staged.remove(id); }
        if (FINAL.contains(next)) { archive(id); }
        synchronized (this) {
            if (FINAL.contains(next)) { transitionLocks.remove(id); }
            else { orders.put(id, entry); }
            if (entry.contains("gauge") && (FINAL.contains(next) || next.equals("review"))) {
                activeGauges.remove(entry.getString("gauge"), id);
            }
        }
    }
}
