package cn.disy920.dimparallel_factory.core;

import java.lang.ref.WeakReference;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

/** One slot per manager and thread, with a direct slot for the server's own thread. */
public final class RecipeContextSlot extends ThreadLocal<Object> {
    private volatile @Nullable WeakReference<Thread> owner;
    // Allocate on the first machine write, away from the owner reference read by all workers.
    private Object[] primary;

    @Override
    public @Nullable Object get() {
        var thread = owner;
        return thread != null && thread.refersTo(Thread.currentThread()) ? primary[0] : super.get();
    }

    @Override
    public void set(@Nullable Object value) {
        var thread = owner;
        if (thread != null ? thread.refersTo(Thread.currentThread())
                : value instanceof BlockEntity && bindOnServer()) {
            primary[0] = value;
        } else {
            super.set(value);
        }
    }

    @Override
    public void remove() {
        var thread = owner;
        if (thread != null && thread.refersTo(Thread.currentThread())) {
            primary[0] = null;
        } else {
            super.remove();
        }
    }

    private boolean bindOnServer() {
        var server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.getRunningThread() == Thread.currentThread() && bind();
    }

    // Called only by the thread claiming its own slot, on set (not get).
    // Publish once. A different server thread always uses an independent slot.
    synchronized boolean bind() {
        if (owner != null) {
            return owner.refersTo(Thread.currentThread());
        }
        primary = new Object[]{super.get()};
        super.remove();
        owner = new WeakReference<>(Thread.currentThread());
        return true;
    }
}
