package cn.disy920.dimparallel_factory.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(5)
class SableJournalMovesTest {
    private static IOException failed(int code) {
        return new IOException("Cannot install .tx_journal.tmp (Win32 error " + code + ")");
    }

    @Test
    void retriesOnlyUntilSuccess() throws IOException {
        var attempts = new AtomicInteger();
        SableJournalMoves.install(() -> {
            switch (attempts.incrementAndGet()) {
                case 1 -> throw failed(5);
                case 2 -> throw failed(32);
                case 3 -> throw failed(33);
            }
        });
        assertEquals(4, attempts.get());
    }

    @Test
    void permanentDenialRemainsAnError() {
        var attempts = new AtomicInteger();
        var denied = failed(5);
        assertSame(denied, assertThrows(IOException.class, () -> SableJournalMoves.install(() -> {
            attempts.incrementAndGet();
            throw denied;
        })));
        assertEquals(7, attempts.get());
    }

    @Test
    void doesNotRetryOtherFailures() {
        for (var error : new IOException[]{failed(2), failed(112), new IOException(), new IOException("other (Win32 error 5)")}) {
            var attempts = new AtomicInteger();
            assertSame(error, assertThrows(IOException.class, () -> SableJournalMoves.install(() -> {
                attempts.incrementAndGet();
                throw error;
            })));
            assertEquals(1, attempts.get());
        }
    }

    @Test
    void interruptionPreservesTheErrorAndInterruptStatus() {
        var error = failed(32);
        try {
            Thread.currentThread().interrupt();
            assertSame(error, assertThrows(IOException.class, () -> SableJournalMoves.install(() -> { throw error; })));
            assertTrue(Thread.currentThread().isInterrupted());
            assertInstanceOf(InterruptedException.class, error.getSuppressed()[0]);
        } finally {
            Thread.interrupted();
        }
    }
}
