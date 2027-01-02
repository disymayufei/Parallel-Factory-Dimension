package cn.disy920.dimparallel_factory.mixin;

import java.util.concurrent.CompletableFuture;
import net.neoforged.neoforge.common.IOUtilities;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = IOUtilities.class, remap = false)
public interface SaveQueueAccessor {
    @Accessor("saveDataTasks")
    static CompletableFuture<Void> dimparallel_factory$saveQueue() {
        throw new AssertionError();
    }
}
