package clock;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Exercise the transformed BetterTPS install method on disposable files outside the world. */
final class JournalProbe {
    static void verify() throws Exception {
        if (java.io.File.separatorChar != '\\') throw new AssertionError("Requires Windows");
        Method install = Class.forName("com.moepus.sablebettertps.storage.RollbackJournal")
            .getDeclaredMethod("install", Path.class, Path.class);
        install.setAccessible(true);
        var denyDelete = (OpenOption)Class.forName("com.sun.nio.file.ExtendedOpenOption")
            .getField("NOSHARE_DELETE").get(null);
        for (boolean destination : new boolean[]{false, true}) {
            var dir = Files.createTempDirectory(Path.of("."), "journal-test-");
            var source = Files.writeString(dir.resolve(".tx_journal"), "new");
            var target = Files.writeString(dir.resolve(".tx_journal.tmp"), "old");
            var file = destination ? target : source;
            try (var held = FileChannel.open(file, StandardOpenOption.READ, denyDelete)) {
                try {
                    install.invoke(null, source, target);
                    throw new AssertionError("permanent conflict not reported");
                } catch (InvocationTargetException failure) {
                    if (!(failure.getCause() instanceof IOException io)
                            || !io.getMessage().endsWith(destination ? "(Win32 error 5)" : "(Win32 error 32)")) {
                        throw failure;
                    }
                }
                if (!Files.readString(source).equals("new") || !Files.readString(target).equals("old")) {
                    throw new AssertionError("failure changed journal contents");
                }
            }
            try (var held = FileChannel.open(file, StandardOpenOption.READ, denyDelete)) {
                var mover = Thread.currentThread();
                var released = new CompletableFuture<Void>();
                // Release only after seeing the first failed move enter its backoff.
                Thread.ofPlatform().daemon().start(() -> {
                    try {
                        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                        while (System.nanoTime() < end) {
                            if (mover.getState() == Thread.State.TIMED_WAITING) {
                                for (var frame : mover.getStackTrace()) {
                                    if (frame.getClassName().endsWith(".SableJournalMoves")) {
                                        held.close();
                                        released.complete(null);
                                        return;
                                    }
                                }
                            }
                            Thread.sleep(1);
                        }
                        throw new AssertionError("no journal retry observed");
                    } catch (Throwable failure) {
                        released.completeExceptionally(failure);
                    }
                });
                install.invoke(null, source, target);
                released.get(4, TimeUnit.SECONDS);
            }
            if (Files.exists(source) || !Files.readString(target).equals("new")) {
                throw new AssertionError("replacement did not finish");
            }
            ClockProbe.log("JOURNAL side=" + (destination ? "target" : "source")
                + " preserved=true retried=true installed=true");
        }
    }
}
