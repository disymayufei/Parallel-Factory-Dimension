package cn.disy920.dimparallel_factory.freight;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordingFile;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

/** Run with the same probe and one distribution jar per disposable test JVM. */
public final class FreightDiskProbe {
    private static final UUID SESSION = new UUID(1, 1);

    static UUID id(int index) {
        return new UUID(2, index + 1);
    }

    static CompoundTag cargo(int index) {
        return cargo(index, 1);
    }

    static CompoundTag cargo(int index, int workers) {
        var tag = new CompoundTag();
        tag.putUUID("owner", new UUID(3, 1));
        tag.putUUID("route", new UUID(4, 1 + index % (7 * workers)));
        tag.putUUID("session", SESSION);
        tag.putLong("sequence", 1 + index / (7 * workers));
        tag.putBoolean("outgoing", false);
        var stack = new CompoundTag();
        stack.putString("id", "minecraft:polished_diorite_slab");
        stack.putInt("count", index % 7 == 6 ? 5 + index % 60 : 1 + index % 4);
        tag.put("stack", stack);
        return tag;
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }

    private static double quantile(long[] sorted, double p) {
        return sorted[(int)Math.ceil(sorted.length * p) - 1] / 1e3;
    }

    private static int replay(FreightJournal journal, Set<UUID> expected, int workers) throws Exception {
        var before = expected.size();
        try (var reader = new FreightAdmissions(journal)) {
            reader.recover(x -> true, new HashSet<>(), entry -> {
                int i = (int)entry.id().getLeastSignificantBits() - 1;
                check(expected.remove(entry.id()) && entry.tag().equals(cargo(i, workers)), "extra or changed " + i);
            });
            check(expected.isEmpty(), "missing " + expected.size());
        }
        return before;
    }

    private static void run(String label, int threads, int n) throws Exception {
        Path dir = Files.createTempDirectory(Path.of(".").toRealPath(), "trial-");
        var journal = new FreightJournal(dir);
        long[] nanos = new long[n];
        var jobs = new ArrayList<Future<?>>();
        var ready = new CountDownLatch(threads);
        var go = new CountDownLatch(1);
        var events = dir.resolveSibling(dir.getFileName() + ".jfr");
        var ids = new HashSet<UUID>();
        var tags = new CompoundTag[n];
        for (int i = 0; i < n; i++) {
            tags[i] = cargo(i, threads);
            ids.add(id(i));
        }
        long elapsed;
        FreightAdmissions.Checkpoint checkpoint;
        try (var log = new FreightAdmissions(journal); var pool = Executors.newFixedThreadPool(threads);
                var rec = new Recording()) {
            rec.enable("jdk.FileForce").withoutThreshold().withoutStackTrace();
            for (int lane = 0; lane < threads; lane++) {
                int t = lane;
                jobs.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    for (int i = t; i < n; i += threads) {
                        var id = id(i);
                        long start = System.nanoTime();
                        log.admit(id, tags[i]);
                        nanos[i] = System.nanoTime() - start;
                        check(log.complete(id), "lost receipt " + i);
                    }
                    return null;
                }));
            }
            check(ready.await(15, TimeUnit.SECONDS), "workers");
            rec.start();
            long start = System.nanoTime();
            go.countDown();
            for (var job : jobs) {
                job.get(90, TimeUnit.SECONDS);
            }
            elapsed = System.nanoTime() - start;
            rec.stop();
            rec.dump(events);
            checkpoint = log.seal();
            if (n >= 3000) {
                int recovered = replay(journal, new HashSet<>(ids), threads);
                check(recovered == n, "long replay");
                long segments;
                try (var files = Files.list(dir)) {
                    segments = files.count();
                }
                try (var clean = new Recording()) {
                    clean.enable("jdk.FileForce").withoutThreshold().withoutStackTrace();
                    clean.start();
                    log.commit(checkpoint);
                    clean.stop();
                    var trace = events.resolveSibling(dir.getFileName() + "-cleanup.jfr");
                    clean.dump(trace);
                    long syncs = RecordingFile.readAllEvents(trace).stream()
                            .filter(e -> e.getEventType().getName().equals("jdk.FileForce"))
                            .filter(e -> Path.of(e.getString("path")).equals(dir)).count();
                    System.out.println("CHECKPOINT segments=" + segments + " cleanupDirs=" + syncs + " covered=" + recovered);
                    check(syncs == (dir.getFileSystem().supportedFileAttributeViews().contains("posix") ? 1 : 0),
                        "unexpected number of cleanup directory syncs");
                    check(!log.changed(), "dirty state");
                    try (var files = Files.list(dir)) {
                        check(files.findAny().isEmpty(), "stranded log");
                    }
                }
            }
        }
        int files = 0, dirs = 0, full = 0;
        var forceNanos = new ArrayList<Long>();
        for (var event : RecordingFile.readAllEvents(events)) {
            if (!event.getEventType().getName().equals("jdk.FileForce")) {
                continue;
            }
            var target = Path.of(event.getString("path")).toAbsolutePath().normalize();
            if (target.equals(dir)) {
                dirs++;
            } else if (target.getParent().equals(dir)) {
                files++;
                if (event.getBoolean("metaData")) {
                    full++;
                }
                forceNanos.add(event.getDuration().toNanos());
            }
        }
        check(files > 0 && files <= n && (threads != 1 || files == n), "unexpected force count " + files);
        long[] forces = forceNanos.stream().mapToLong(x -> x).sorted().toArray();
        int restored = n >= 3000 ? n : replay(journal, ids, threads);
        Arrays.sort(nanos);
        System.out.printf(Locale.ROOT,
            "TRIAL label=%s threads=%d n=%d frame=%d file=%d meta=%d data=%d dir=%d totalMs=%.3f meanUs=%.3f " +
            "p50Us=%.3f p95Us=%.3f p99Us=%.3f maxUs=%.3f forceUs=%.3f forceP95Us=%.3f replay=%d%n",
            label, threads, n, FreightFrames.encode(new FreightFrames.Entry(id(0), tags[0])).remaining(),
            files, full, files - full, dirs, elapsed / 1e6, Arrays.stream(nanos).average().orElseThrow() / 1e3,
            quantile(nanos, .5), quantile(nanos, .95), quantile(nanos, .99), quantile(nanos, 1),
            Arrays.stream(forces).average().orElseThrow() / 1e3, quantile(forces, .95), restored);
    }

    // A partial checkpoint, a new segment and a completed extraction without a world save.
    private static void crash(String phase, Path root) throws Exception {
        var journal = new FreightJournal(root);
        if (phase.equals("cut")) {
            var log = new FreightAdmissions(journal);
            for (int i = 0; i < 21; i++) {
                log.admit(id(i), cargo(i));
                if (i < 14) {
                    check(log.complete(id(i)), "completion " + i);
                }
            }
            var save = log.seal();
            for (int i = 14; i < 21; i++) {
                check(log.complete(id(i)), "unconfirmed " + i);
            }
            log.commit(save);
            for (int i = 21; i < 28; i++) {
                log.admit(id(i), cargo(i));
            }
            // This process only operates on a disposable directory created by the runner.
            Runtime.getRuntime().halt(63);
        }
        if (phase.equals("replay")) {
            var expected = new HashSet<UUID>();
            for (int i = 14; i < 28; i++) {
                expected.add(id(i));
            }
            check(replay(journal, expected, 1) == 14, "replay");
            try (var restored = new FreightAdmissions(journal)) {
                restored.recover(x -> true, new HashSet<>(), entry -> {});
                for (int i = 14; i < 21; i++) {
                    check(restored.complete(id(i)), "ack " + i);
                }
                restored.commit(restored.seal());
                restored.exportOnStop();
            }
        }
        try (var files = Files.list(root)) {
            check(files.count() == 7, "unexpected export");
        }
        for (int i = 21; i < 28; i++) {
            check(cargo(i).equals(NbtIo.read(journal.file(id(i), "parcel"))), "bad export " + i);
        }
        System.out.println("RESTART " + phase + " OK");
    }

    public static void main(String[] args) throws Exception {
        check(Files.exists(Path.of(".freight-probe-only")), "use a disposable directory");
        if (args[0].equals("limited")) {
            // Runner restricts only this process to files smaller than one extent.
            var journal = new FreightJournal(Path.of("limited"));
            var expected = new HashSet<UUID>();
            try (var log = new FreightAdmissions(journal)) {
                for (int i = 0; i < 20; i++) {
                    log.admit(id(i), cargo(i));
                    expected.add(id(i));
                }
            }
            try (var files = Files.list(journal.directory)) {
                var all = files.toList();
                check(all.size() == 1 && Files.size(all.getFirst()) == 212 * 20, "legacy fallback");
            }
            check(replay(journal, expected, 1) == 20, "missing fallback records");
            System.out.println("LIMITED fallback OK");
            return;
        }
        if (!args[0].equals("measure")) {
            check(Set.of("cut", "replay", "export").contains(args[0]) && args[1].matches("[a-z0-9]+"), "mode");
            crash(args[0], Path.of(args[1]));
            return;
        }
        System.out.println("STORE " + Files.getFileStore(Path.of(".")).type() + " java=" + Runtime.version());
        run("warm", 1, 84);
        run("warm", 4, 84);
        for (String n : Arrays.copyOfRange(args, 2, args.length)) {
            if (n.equals("long")) {
                run(args[1], 1, 3000);
            } else {
                run(args[1], Integer.parseInt(n), 700);
            }
        }
    }
}
