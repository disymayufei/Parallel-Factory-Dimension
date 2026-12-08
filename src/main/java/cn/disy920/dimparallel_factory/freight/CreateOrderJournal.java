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
    private final Set<String> blockedGauges = new HashSet<>();
    private final ArrayDeque<UUID> waiting = new ArrayDeque<>();

    public CreateOrderJournal(Path directory) throws IOException {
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
            if (tag.contains("gauge") && Set.of("packing", "checkpoint", "review").contains(state)) {
                blockedGauges.add(tag.getString("gauge"));
            }
            switch (tag.getString("state")) {
                case "queued", "checkpoint" -> waiting.add(id);
                case "packing" -> transition(id, "review", "打包时服务中断，请核对库存和包裹", null);
                case "short", "packed", "partial", "closed" -> archive(id);
                case "review" -> { }
                default -> throw new IOException("Unknown Create order state for " + id);
            }
        }
    }

    public synchronized UUID enqueue(CompoundTag data) throws IOException {
        UUID id = UUID.randomUUID();
        var entry = data.copy();
        entry.putUUID("id", id);
        entry.putLong("time", System.currentTimeMillis());
        entry.putLong("sequence", ++sequence);
        entry.putString("state", "queued");
        files.write(id, "order", entry);
        orders.put(id, entry);
        if (entry.hasUUID("owner")) { index(entry); }
        waiting.add(id);
        return id;
    }

    public synchronized UUID beginGauge(CompoundTag input) throws IOException {
        String gauge = input.getString("gauge");
        if (blockedGauges.contains(gauge)) { throw new IllegalStateException("Unresolved gauge order"); }
        UUID id = UUID.randomUUID();
        var entry = input.copy();
        entry.putUUID("id", id);
        entry.putLong("time", System.currentTimeMillis());
        entry.putLong("sequence", ++sequence);
        entry.putString("state", "packing");
        files.write(id, "order", entry);
        orders.put(id, entry);
        blockedGauges.add(gauge);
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
        orders.remove(id);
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

    public synchronized boolean blockedGauge(String key) { return blockedGauges.contains(key); }
    public synchronized Set<String> blockedGauges() { return Set.copyOf(blockedGauges); }
    public synchronized Set<UUID> waitingPlayerOrders() {
        var ids = new HashSet<UUID>();
        for (UUID id : waiting) {
            if (!orders.get(id).contains("gauge")) { ids.add(id); }
        }
        return ids;
    }
    public synchronized int queued() { return waiting.size(); }
    public synchronized UUID poll() { return waiting.poll(); }
    public synchronized void defer(UUID id) { waiting.add(id); }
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

    public synchronized void transition(UUID id, String next, String detail, CompoundTag counts) throws IOException {
        var entry = orders.get(id).copy();
        entry.putString("state", next);
        entry.putString("detail", detail);
        if (counts != null) {
            entry.put("contents", counts);
        }
        files.write(id, "order", entry);
        orders.put(id, entry);
        if (entry.contains("gauge") && Set.of("packed", "partial", "closed").contains(next)) {
            blockedGauges.remove(entry.getString("gauge"));
        }
        if (FINAL.contains(next)) { archive(id); }
    }
}
