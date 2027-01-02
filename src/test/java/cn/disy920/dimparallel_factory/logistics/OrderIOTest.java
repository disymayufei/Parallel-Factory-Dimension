package cn.disy920.dimparallel_factory.logistics;

import cn.disy920.dimparallel_factory.freight.CreateOrderJournal;
import java.nio.file.Path;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class OrderIOTest {
    @Test void liveAdmissionCannotResubmitExistingRecords(@TempDir Path dir) throws Exception {
        try (var io = new OrderIO(new CreateOrderJournal(dir))) {
            for (var key : new String[] {"state", "id", "contents", "gauge"}) {
                var request = new CompoundTag();
                request.putBoolean("redstone", true);
                request.putString(key, "packing");
                assertFalse(io.enqueueOrder(request, ignored -> fail()));
            }
            for (int i = 0; i < 16; i++) {
                var request = new CompoundTag();
                request.putBoolean("redstone", true);
                assertTrue(io.enqueueOrder(request, ignored -> {}));
            }
        }
        assertEquals(16, new CreateOrderJournal(dir).pendingOrders().size());
    }

    @Test void shutdownPersistsWaitingPulsesOnceInOrder(@TempDir Path dir) throws Exception {
        try (var io = new OrderIO(new CreateOrderJournal(dir))) {
            while (io.trySubmit(j -> true, ignored -> {})) {
                // No server tick to drain completed work before shutdown.
            }
            for (String address : new String[]{"first", "second"}) {
                var request = new CompoundTag();
                request.putBoolean("redstone", true);
                request.putString("address", address);
                assertTrue(io.enqueueOrder(request, ignored -> {}));
            }
        }
        var recovered = new CreateOrderJournal(dir);
        var pending = recovered.pendingOrders();
        assertEquals(2, pending.size());
        assertEquals("first", pending.getFirst().getString("address"));
        assertEquals("second", pending.getLast().getString("address"));
    }

    @Test void orderlyStopPersistsStagedAndNotYetDrainedRequestsInOrder(@TempDir Path dir) throws Exception {
        try (var io = new OrderIO(new CreateOrderJournal(dir))) {
            for (int i = 0; i < 16; i++) {
                var request = new CompoundTag();
                request.putBoolean("redstone", true);
                request.putInt("pulse", i);
                assertTrue(io.enqueueOrder(request, ignored -> {}));
            }
            io.drain();
        }
        var pending = new CreateOrderJournal(dir).pendingOrders();
        assertEquals(16, pending.size());
        for (int i = 0; i < 16; i++) { assertEquals(i, pending.get(i).getInt("pulse")); }
    }
}
