package cn.disy920.dimparallel_factory.freight;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** The receipt and remaining stock count are saved together in the receiving terminal. */
final class FreightInbox {
    private UUID route;
    private long sequence;
    private int remaining;

    long sequence(UUID routeId) {
        return routeId.equals(route) ? sequence : 0;
    }

    int remaining() {
        return remaining;
    }

    void receive(UUID routeId, long delivery, int count) {
        if (delivery <= sequence(routeId) || remaining != 0 || count <= 0) {
            throw new IllegalStateException("Out-of-order freight delivery");
        }
        route = routeId;
        sequence = delivery;
        remaining = count;
    }

    void take(int count) {
        if (count < 1 || count > remaining) {
            throw new IllegalArgumentException("Invalid freight extraction");
        }
        remaining -= count;
    }

    void save(CompoundTag tag) {
        if (route != null) {
            tag.putUUID("freightRoute", route);
            tag.putLong("freightSequence", sequence);
            tag.putInt("freightRemaining", remaining);
        }
    }

    void load(CompoundTag tag) {
        route = tag.hasUUID("freightRoute") ? tag.getUUID("freightRoute") : null;
        sequence = tag.getLong("freightSequence");
        remaining = tag.getInt("freightRemaining");
    }
}
