package cn.disy920.dimparallel_factory.core;

import java.io.IOException;

/** A short-lived Windows handle without FILE_SHARE_DELETE can block either side of MoveFileEx. */
public final class SableJournalMoves {
    private SableJournalMoves() {}

    @FunctionalInterface
    public interface Move {
        void run() throws IOException;
    }

    public static void install(Move move) throws IOException {
        for (int delay = 4; ; delay *= 2) {
            try {
                move.run();
                return;
            } catch (IOException failure) {
                // These two BetterTPS builds expose the Win32 result only in the IOException message.
                // Fail closed on an unknown format. Six sleeps total 252 ms even on a permanent denial.
                String message = failure.getMessage();
                if (delay > 128 || message == null || !message.startsWith("Cannot install ")
                        || !(message.endsWith("(Win32 error 5)") || message.endsWith("(Win32 error 32)")
                            || message.endsWith("(Win32 error 33)"))) {
                    throw failure;
                }
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    failure.addSuppressed(interrupted);
                    throw failure;
                }
            }
        }
    }
}
