package cn.disy920.dimparallel_factory.core;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Map;
import java.util.function.ToLongFunction;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * A negative lookup for Create Lazy Tick's clock requests. Only the packet
 * queue writes this index, under its monitor. Readers never touch the mutable
 * queue or edit a published set. A coordinate match in another dimension is
 * harmless because the original lookup still verifies the entire key.
 */
public final class LazyClockRequests {
    private static volatile @Nullable LongSet positions;

    private LazyClockRequests() {}

    public static boolean mayHaveRequest(BlockPos pos) {
        var snapshot = positions;
        return snapshot != null && snapshot.contains(pos.asLong());
    }

    public static <T> void publish(Map<T, ? extends Map<?, ?>> requests, ToLongFunction<T> position) {
        LongSet next = null;
        for (var entry : requests.entrySet()) {
            // The upstream queue can leave an empty bucket when it is full.
            if (!entry.getValue().isEmpty()) {
                if (next == null) {
                    next = new LongOpenHashSet(requests.size());
                }
                next.add(position.applyAsLong(entry.getKey()));
            }
        }
        positions = next;
    }
}
