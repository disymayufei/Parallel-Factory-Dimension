package cn.disy920.dimparallel_factory.logistics;

import cn.disy920.dimparallel_factory.freight.CreateOrderJournal;
import java.nio.file.Path;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class OrderIOTest {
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
        assertEquals(2, recovered.queued());
        assertEquals("first", recovered.get(recovered.poll()).getString("address"));
        assertEquals("second", recovered.get(recovered.poll()).getString("address"));
        assertNull(recovered.poll());
    }
}
