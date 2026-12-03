package cn.disy920.dimparallel_factory.freight;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FreightJournalTest {
    @Test
    void interruptedPartialWithdrawalReplaysWithoutDuplicatingTheReceipt(@TempDir Path world) throws Exception {
        var journal = new FreightJournal(world);
        UUID batch = UUID.randomUUID(), receiptId = UUID.randomUUID();
        var original = new CompoundTag();
        original.putInt("count", 32);
        journal.write(batch, "parcel", original);
        var receipt = new CompoundTag();
        receipt.putInt("count", 8);
        var staged = new CompoundTag();
        staged.putInt("count", 24);
        staged.putUUID("split_receipt_id", receiptId);
        staged.put("split_receipt", receipt);
        for (boolean alreadyWroteReceipt : new boolean[]{false, true}) {
            journal.write(batch, "split", staged);
            if (alreadyWroteReceipt) {
                journal.write(receiptId, "parcel", receipt);
            }
            var reopened = new FreightJournal(world);
            assertEquals(24, NbtIo.read(reopened.file(batch, "parcel")).getInt("count"));
            assertEquals(receipt, NbtIo.read(reopened.file(receiptId, "parcel")));
            try (var files = Files.list(world)) { assertEquals(2, files.count()); }
        }
    }

    @Test
    void outputReceiptReplacesEscrowAndSurvivesReopen(@TempDir Path world) throws Exception {
        FreightJournal journal = new FreightJournal(world);
        UUID parcel = UUID.randomUUID();
        var cargo = new CompoundTag();
        cargo.putUUID("session", journal.session);
        cargo.putString("address", "factory A");
        journal.write(parcel, "parcel", cargo);
        var receipt = cargo.copy();
        receipt.putBoolean("outgoing", true);
        journal.write(parcel, "parcel", receipt);
        FreightJournal reopened = new FreightJournal(world);
        assertEquals(receipt, NbtIo.read(reopened.file(parcel, "parcel")));
        assertFalse(reopened.clean(journal.session));
        try (var files = Files.list(world)) { assertEquals(1, files.count()); }
        journal.write(journal.session, "clean", new CompoundTag());
        assertTrue(reopened.clean(journal.session));
        assertFalse(reopened.clean(reopened.session));
    }
}
