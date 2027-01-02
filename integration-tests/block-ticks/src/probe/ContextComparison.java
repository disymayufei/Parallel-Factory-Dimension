package probe;

import com.illusivesoulworks.polymorph.api.common.base.IRecipeContext;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.world.item.crafting.RecipeManager;

import static probe.TickBench.check;

/**
 * Disposable server ONLY. Switch the context backing store while keeping the
 * same game, JIT, data, timer and both accessor call sites. The control deliberately
 * reproduces Polymorph's shared field. No part of this class ships with the mod.
 */
final class ContextComparison extends ThreadLocal<Object> {
    private static final VarHandle SHARED = originalField();
    private static volatile int epoch = 1;
    private final RecipeManager manager;
    private final ThreadLocal<Object> isolated;

    private ContextComparison(RecipeManager manager, ThreadLocal<Object> isolated) {
        this.manager = manager;
        this.isolated = isolated;
    }

    private static VarHandle originalField() {
        try {
            var lookup = MethodHandles.privateLookupIn(RecipeManager.class, MethodHandles.lookup());
            return lookup.findVarHandle(RecipeManager.class, "polymorph$context", Object.class);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    @SuppressWarnings("unchecked")
    static void install(RecipeManager manager) throws ReflectiveOperationException {
        check("disposable".equals(System.getProperty("tickbench"))
            && Files.isRegularFile(Path.of(".tick-test-only")), "unmarked comparison server");
        var field = RecipeManager.class.getDeclaredField("dimparallel_factory$recipeContext");
        field.setAccessible(true);
        var real = (ThreadLocal<Object>) field.get(manager);
        check(real.get() == null, "context already in use");
        var slot = new ContextComparison(manager, real);
        field.set(manager, slot);
        var api = (IRecipeContext) manager;
        for (int mode : new int[]{-1, 1}) {
            epoch = mode;
            Object token = new Object();
            api.polymorph$setContext(token);
            check(api.polymorph$getContext() == token, "API did not return the marker");
            check((SHARED.get(manager) == token) == (mode < 0), "shared slot did not switch");
            check((real.get() == token) == (mode > 0), "local slot did not switch");
            api.polymorph$setContext(null);
            check(api.polymorph$getContext() == null, "stale context");
        }
        System.out.println("PROBE_SWITCH shared and thread-local reads and writes verified");
    }

    static void select(int block, boolean isolated) {
        epoch = isolated ? block + 1 : -block - 1;
    }

    static int epoch() {
        return epoch;
    }

    @Override
    public Object get() {
        return epoch > 0 ? isolated.get() : SHARED.get(manager);
    }

    @Override
    public void set(Object value) {
        if (epoch > 0) {
            isolated.set(value);
        } else {
            SHARED.set(manager, value);
        }
    }
}
