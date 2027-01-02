package cn.disy920.dimparallel_factory.freight;

import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Persistent identity belongs to a transported wrapper, never to the player's ItemStack. */
public final class BeltSnapshots {
    private BeltSnapshots() {}

    public record Stamp(UUID token, BlockPos controller, CompoundTag contents, BeltDebits.Legacy legacy) {}

    public interface Transport {
        Stamp dimparallel_factory$stamp();
        void dimparallel_factory$stamp(Stamp value);
    }

    static final Stamp UNKNOWN = new Stamp(null, null, null, null);

    private static UUID fresh() {
        var random = ThreadLocalRandom.current();
        return new UUID(random.nextLong(), random.nextLong());
    }

    public static void capture(BeltBlockEntity belt, CompoundTag nbt, boolean loading) {
        if ((belt.getLevel() != null && belt.getLevel().isClientSide)
                || !belt.isController() || !nbt.contains("Inventory", Tag.TAG_COMPOUND)) {
            return;
        }
        var items = belt.getInventory().getTransportedItems();
        if (items.isEmpty()) {
            return;
        }
        var saved = nbt.getCompound("Inventory").getList("Items", Tag.TAG_COMPOUND);
        int index = 0;
        for (var stack : items) {
            var holder = (Transport)stack;
            if (items.size() != saved.size()) {
                holder.dimparallel_factory$stamp(UNKNOWN);
                continue;
            }
            var record = saved.getCompound(index++);
            if (stack.stack.isEmpty()) {
                continue;
            }
            var payload = record.getCompound("Item");
            if (loading) {
                if (record.contains(BeltDebits.TOKEN) && !record.hasUUID(BeltDebits.TOKEN)) {
                    holder.dimparallel_factory$stamp(UNKNOWN);
                    continue;
                }
                // The first post-upgrade write may not have reached disk at a crash.
                // Retain the original slot AND complete old carrier, including its
                // position and movement state, for that one pre-upgrade image.
                var legacy = record.hasUUID(BeltDebits.TOKEN) ? null : BeltDebits.legacy(index - 1, record);
                var token = legacy == null ? record.getUUID(BeltDebits.TOKEN) : fresh();
                var contents = legacy == null ? payload.copy() : legacy.carrier().getCompound("Item");
                holder.dimparallel_factory$stamp(new Stamp(token, belt.getBlockPos(), contents, legacy));
                continue;
            }
            var stamp = holder.dimparallel_factory$stamp();
            // A terminal may be connected AFTER the last save. Never emit another
            // anonymous occupied slot, even on an as-yet unconnected controller.
            if (stamp == null) {
                stamp = new Stamp(fresh(), belt.getBlockPos(), payload.copy(), null);
                holder.dimparallel_factory$stamp(stamp);
            }
            if (stamp == UNKNOWN || !stamp.controller.equals(belt.getBlockPos())
                    || !BeltDebits.remainingOf(stamp.contents, payload)) {
                holder.dimparallel_factory$stamp(UNKNOWN);
                record.putUUID(BeltDebits.TOKEN, fresh());
                continue;
            }
            record.putUUID(BeltDebits.TOKEN, stamp.token);
        }
    }
}
