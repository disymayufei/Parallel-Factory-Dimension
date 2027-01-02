package cn.disy920.dimparallel_factory.freight;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordingFile;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.ChunkPos;

/** Isolated batch writer / crash recovery supplement. Never open an existing game directory. */
public final class BeltJournalProbe {
    static final int WIDTH = 7;
    static final String NETHER = "minecraft:the_nether";
    static void check(boolean value, String why) {
        if (!value) throw new AssertionError(why);
    }
    static BlockPos pos(int lane) { return new BlockPos(lane * 16 + 4, 90, 4); }
    static UUID id(int lane, int seq) { return new UUID(101 + lane, seq); }
    static UUID token(int lane, int seq) { return new UUID(301 + lane, seq); }
    static CompoundTag cargo(int lane, int seq) {
        var tag = FreightDiskProbe.cargo(lane);
        tag.putUUID("route", new UUID(500, lane));
        tag.putLong("sequence", seq);
        var stack = new CompoundTag();
        stack.putString("id", "minecraft:stone");
        stack.putInt("count", 9);
        tag.put("stack", stack);
        BeltDebits.stamp(tag, NETHER, pos(lane), token(lane, seq), 12, null);
        return tag;
    }
    static CompoundTag image(int lane, int sequence) {
        var world = new CompoundTag();
        var blocks = new ListTag();
        world.put("block_entities", blocks);
        if (sequence == 0) return world;
        var controller = new CompoundTag();
        controller.putString("id", "create:belt");
        controller.putBoolean("IsController", true);
        controller.putInt("x", pos(lane).getX());
        controller.putInt("y", pos(lane).getY());
        controller.putInt("z", pos(lane).getZ());
        var inventory = new CompoundTag();
        var items = new ListTag();
        var item = new CompoundTag();
        item.putUUID(BeltDebits.TOKEN, token(lane, sequence));
        var stack = cargo(lane, sequence).getCompound("stack");
        stack.putInt("count", 12);
        item.put("Item", stack);
        items.add(item);
        inventory.put("Items", items);
        controller.put("Inventory", inventory);
        blocks.add(controller);
        return world;
    }
    static List<Path> segments(FreightJournal j) throws Exception {
        try (var files = Files.newDirectoryStream(j.directory, "*.admissions")) {
            var result = new ArrayList<Path>();
            files.forEach(result::add);
            return result;
        }
    }
    static void write(FreightJournal journal, int workers, int groups, boolean reserved) throws Exception {
        check(segments(journal).isEmpty(), "used directory");
        var log = new FreightAdmissions(journal);
        var gate = new CountDownLatch(1);
        var trace = Path.of("groups.jfr");
        try (var pool = Executors.newFixedThreadPool(workers); var rec = reserved ? new Recording() : null) {
            if (rec != null) {
                rec.enable("jdk.FileForce").withoutThreshold().withoutStackTrace();
                rec.start();
            }
            var tasks = new ArrayList<Future<?>>();
            for (int worker = 0; worker < workers; worker++) {
                int base = worker * WIDTH;
                tasks.add(pool.submit(() -> {
                    gate.await();
                    for (int seq = 1; seq <= groups; seq++) {
                        var batch = new ArrayList<FreightAdmissions.Withdrawal>();
                        for (int lane = base; lane < base + WIDTH; lane++) {
                            var entry = new FreightFrames.Entry(id(lane, seq), cargo(lane, seq));
                            batch.add(new FreightAdmissions.Withdrawal(entry, FreightFrames.encode(entry)));
                        }
                        log.admitWithdrawn(batch);
                        if (seq < groups) {
                            for (int lane = base; lane < base + WIDTH; lane++)
                                check(log.complete(id(lane, seq)), "missing receipt");
                        }
                    }
                    return null;
                }));
            }
            gate.countDown();
            for (var task : tasks) task.get(150, TimeUnit.SECONDS);
            if (rec != null) {
                rec.stop();
                rec.dump(trace);
            }
        }
        var paths = segments(journal);
        check(!paths.isEmpty() && paths.stream().allMatch(p -> FreightFrames.reserved(p) == reserved), "wrong format");
        int data = 0, metadata = 0, dirs = 0;
        if (reserved) {
            try (var jfr = new RecordingFile(trace)) {
                while (jfr.hasMoreEvents()) {
                    var event = jfr.readEvent();
                    if (!event.getEventType().getName().equals("jdk.FileForce")) continue;
                    var file = Path.of(event.getString("path")).toAbsolutePath().normalize();
                    if (file.equals(journal.directory)) dirs++;
                    else if (journal.directory.equals(file.getParent())) {
                        data++;
                        if (event.getBoolean("metaData")) metadata++;
                    }
                }
            }
            check(data == groups * workers && metadata == paths.size(), "forces " + data + "/" + metadata + "/" + paths.size());
        }
        System.out.printf("WRITTEN workers=%d groups=%d orders=%d reserved=%s segments=%d files=%d meta=%d dirs=%d%n",
                workers, workers * groups, workers * groups * WIDTH, reserved, paths.size(), data, metadata, dirs);
        System.out.flush();
        Runtime.getRuntime().halt(63);
    }
    static void recover(FreightJournal j, int workers, int groups) throws Exception {
        try (var log = new FreightAdmissions(j)) {
            var seen = new HashSet<UUID>();
            log.recover(route -> true, new HashSet<>(), entry -> {
                int lane = Math.toIntExact(entry.id().getMostSignificantBits() - 101);
                int seq = Math.toIntExact(entry.id().getLeastSignificantBits());
                check(seen.add(entry.id()) && cargo(lane, seq).equals(entry.tag()), "conflicting row");
                check(log.debits.blocked(token(lane, seq)), "early release");
            });
            check(seen.size() == groups * workers * WIDTH, "missing rows");
            var snap = log.debits.snapshot();
            check(snap.size() == workers * WIDTH, "sources");
            for (int lane = 0; lane < workers * WIDTH; lane++) {
                var chunk = new ChunkPos(pos(lane));
                var old = image(lane, groups);
                var key = new BeltDebits.Location(NETHER, chunk);
                log.debits.confirm(key, snap.get(key), old);
                check(log.debits.blocked(token(lane, groups)), "still on disk");
                check(log.debits.reconcile(NETHER, chunk, old), "not removed");
                check(!log.debits.reconcile(NETHER, chunk, old), "double removal");
                for (int seq = 1; seq < groups; seq++)
                    check(log.complete(id(lane, seq)), "missing order");
            }
            log.commit(log.seal());
            check(log.changed(), "dropped stale source guard");
            for (var entry : log.debits.snapshot().entrySet())
                log.debits.confirm(entry.getKey(), entry.getValue(), image(0, 0));
            check(log.debits.empty(), "unsettled");
            log.commit(log.seal());
            check(!log.changed(), "unsettled receipts");
            log.exportOnStop();
            check(segments(j).isEmpty(), "unclean export");
            System.out.printf("RECOVERED orders=%d pending=%d duplicates=0%n", seen.size(), workers * WIDTH);
        }
    }
    static void checkOld(FreightJournal j, boolean reject, int workers) throws Exception {
        if (reject) {
            try (var files = Files.newDirectoryStream(j.directory, "*.admissions")) {
                int rejected = 0;
                for (var path : files) {
                    try {
                        FreightFrames.read(path, row -> { throw new AssertionError("old reader offered new row"); });
                        throw new AssertionError("old reader silently accepted new segment");
                    } catch (IOException expected) {
                        rejected++;
                    }
                }
                check(rejected > 0, "empty rollback");
                System.out.println("OLD READER rejected=" + rejected);
            }
        } else {
            int count = 0;
            try (var files = Files.newDirectoryStream(j.directory, "*.parcel")) {
                for (var path : files) {
                    var tag = NbtIo.read(path);
                    check(tag.getCompound("stack").getInt("count") == 9, "wrong legacy quantity");
                    count++;
                }
            }
            check(count == workers * WIDTH, "legacy count");
            System.out.println("OLD READER parcels=" + count);
        }
    }
    public static void main(String[] args) throws Exception {
        check(Files.isRegularFile(Path.of(".freight-probe-only")), "disposable directory required");
        check(Set.of("regular", "small").contains(args[1]), "path");
        var j = new FreightJournal(Path.of(args[1]).toAbsolutePath().normalize());
        boolean reserved = args[1].equals("regular");
        int workers = reserved ? 8 : 1;
        int groups = reserved ? 128 : 6;
        switch (args[0]) {
            case "write" -> write(j, workers, groups, reserved);
            case "recover" -> recover(j, workers, groups);
            case "reject", "legacy" -> checkOld(j, args[0].equals("reject"), workers);
            default -> throw new IllegalArgumentException();
        }
    }
}
