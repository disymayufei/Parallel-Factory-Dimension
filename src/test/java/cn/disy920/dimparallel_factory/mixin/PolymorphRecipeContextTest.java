package cn.disy920.dimparallel_factory.mixin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import net.minecraft.world.item.crafting.RecipeManager;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PolymorphRecipeContextTest {
    // Exercise the same methods as the transformed game without making
    // Polymorph a dependency of the main source set or the unit tests.
    private static final class Slot extends PolymorphRecipeContextMixin {
        private final Method read;
        private final Method write;

        Slot() throws ReflectiveOperationException {
            var type = PolymorphRecipeContextMixin.class;
            read = type.getDeclaredMethod("dimparallel_factory$getRecipeContext", RecipeManager.class);
            write = type.getDeclaredMethod("dimparallel_factory$setRecipeContext", RecipeManager.class, Object.class);
            read.setAccessible(true);
            write.setAccessible(true);
        }

        Object get() throws ReflectiveOperationException {
            return read.invoke(this, (Object) null);
        }

        void set(Object token) throws ReflectiveOperationException {
            write.invoke(this, null, token);
        }
    }

    @Test
    void managersKeepSeparateReplaceableSlotsOnTheSameThread() throws Exception {
        var a = new Slot();
        var b = new Slot();
        var token = new Object();
        assertNull(a.get());
        a.set(token);
        assertNull(b.get());
        b.set(b);
        a.set(a);
        assertSame(a, a.get());
        a.set(null);
        assertNull(a.get());
        assertSame(b, b.get());
        b.set(null);
    }

    @Test
    void exceptionalExitOnlyClearsTheFailingMachine() throws Exception {
        var manager = new Slot();
        Object current = new Object();
        manager.set(current);
        manager.dimparallel_factory$clearFailedMachine(new Object());
        assertSame(current, manager.get());
        manager.dimparallel_factory$clearFailedMachine(current);
        assertNull(manager.get());
    }

    @Test
    void clearingOneWorkerCannotOverwriteAnotherWorkerOrTheOwner() throws Exception {
        int workers = 8;
        var manager = new Slot();
        var ready = new CountDownLatch(workers);
        var release = new CountDownLatch(1);
        var results = new ArrayList<Future<Void>>();
        var pool = Executors.newFixedThreadPool(workers);
        var owner = new Object();
        try {
            manager.set(owner);
            for (int i = 0; i < workers; i++) {
                results.add(pool.submit(() -> {
                    var marker = new Object();
                    Object initial = manager.get();
                    manager.set(marker);
                    ready.countDown();
                    assertTrue(release.await(20, TimeUnit.SECONDS));
                    assertNull(initial);
                    assertSame(marker, manager.get());
                    for (int j = 0; j < 4096; j++) {
                        manager.set(marker);
                        assertSame(marker, manager.get());
                        manager.set(null);
                        assertNull(manager.get());
                    }
                    return null;
                }));
            }
            assertTrue(ready.await(20, TimeUnit.SECONDS));
            assertSame(owner, manager.get());
            release.countDown();
            for (var task : results) {
                task.get(20, TimeUnit.SECONDS);
            }
            assertSame(owner, manager.get());
        } finally {
            release.countDown();
            manager.set(null);
            pool.shutdownNow();
        }
    }
}
