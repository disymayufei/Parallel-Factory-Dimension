package cn.disy920.dimparallel_factory.core;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RecipeContextSlotTest {
    @Test
    void ownerMaySpecializeWhileAnotherThreadHasAnActiveSlot() throws Exception {
        var slot = new RecipeContextSlot();
        var main = new Object();
        var ready = new CountDownLatch(1);
        var publish = new CountDownLatch(1);
        slot.set(main);
        try (var worker = Executors.newSingleThreadExecutor()) {
            var future = worker.submit(() -> {
                var marker = new Object();
                slot.set(marker);
                ready.countDown();
                assertTrue(publish.await(10, TimeUnit.SECONDS));
                assertFalse(slot.bind());
                assertSame(marker, slot.get());
                slot.set(null);
                assertNull(slot.get());
                return true;
            });
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            assertTrue(slot.bind());
            publish.countDown();
            assertSame(main, slot.get());
            slot.set(slot);
            assertTrue(future.get(10, TimeUnit.SECONDS));
            assertSame(slot, slot.get());
            assertTrue(slot.bind());
            slot.remove();
            assertNull(slot.get());
        } finally {
            publish.countDown();
            slot.remove();
        }
    }

    @Test
    void retiredOwnerDoesNotGrantAccessToAnotherThread() throws Exception {
        var slot = new RecipeContextSlot();
        try (var worker = Executors.newSingleThreadExecutor()) {
            worker.submit(() -> {
                assertTrue(slot.bind());
                slot.set(new Object());
            }).get(10, TimeUnit.SECONDS);
        }
        assertFalse(slot.bind());
        assertNull(slot.get());
        slot.set(this);
        assertSame(this, slot.get());
        slot.remove();
        assertNull(slot.get());
    }
}
