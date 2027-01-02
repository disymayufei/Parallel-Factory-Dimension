package cn.disy920.dimparallel_factory.core;

import java.util.IdentityHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;

/**
 * A film printer asks the same filtered bridge for every line of a single display
 * update. Read its visible stacks once, preserving the real component comparison.
 * The payment and extraction methods never consult these display snapshots.
 */
public final class FilmBudgetPreview {
    public interface Bridge {}

    public interface Source {
        IItemHandler dimparallel_factory$previewHandler();
    }

    private static final ThreadLocal<FilmBudgetPreview> ACTIVE = new ThreadLocal<>();
    private final ServerLevel level;
    private final BlockPos printer;
    private @Nullable IdentityHashMap<IItemHandler, Inventory> views;
    // Bound temporary memory even when another mod advertises a virtual inventory.
    private int remaining = 8192;

    private FilmBudgetPreview(ServerLevel level, BlockPos printer) {
        this.level = level;
        this.printer = printer;
    }

    public static void run(ServerLevel level, BlockPos printer, Runnable refresh) {
        var outer = ACTIVE.get();
        ACTIVE.set(new FilmBudgetPreview(level, printer));
        try {
            refresh.run();
        } finally {
            if (outer == null) {
                ACTIVE.remove();
            } else {
                ACTIVE.set(outer);
            }
        }
    }

    // A short shopping list cannot amortize copying the bridge contents.
    public static void prepare(int lines) {
        var current = ACTIVE.get();
        if (current != null && lines >= 3) {
            current.views = new IdentityHashMap<>(6);
        }
    }

    public static boolean readBridge(BlockEntity printer) {
        var current = ACTIVE.get();
        return current != null && current.level == printer.getLevel() && current.printer.equals(printer.getBlockPos())
            && current.views != null && !current.views.isEmpty();
    }

    /** A negative result asks the original material source to handle the query. */
    public static int available(ServerLevel level, BlockPos printer, Object source, ItemStack wanted) {
        var current = ACTIVE.get();
        if (current == null || current.views == null || current.level != level || !current.printer.equals(printer)
                || !(source instanceof Source access) || wanted.isEmpty()) {
            return -1;
        }
        var handler = access.dimparallel_factory$previewHandler();
        if (!(handler instanceof Bridge)) {
            return -1;
        }
        var view = current.snapshot(handler);
        if (view == null) {
            return -1;
        }
        return view.count(wanted);
    }

    private @Nullable Inventory snapshot(IItemHandler handler) {
        int slots = handler.getSlots();
        var view = views.get(handler);
        if (view != null && view.slots == slots) {
            return view;
        }
        if (slots <= 0 || slots > remaining) {
            views.remove(handler);
            return null;
        }
        remaining -= slots;
        view = new Inventory(slots);
        for (int i = 0; i < slots; i++) {
            if (i > 0 && handler.getSlots() != slots) {
                views.remove(handler);
                return null;
            }
            var stack = handler.getStackInSlot(i);
            if (!stack.isEmpty()) {
                view.add(stack);
            }
        }
        views.put(handler, view);
        return view;
    }

    private static final class Inventory {
        private final int slots;
        private final IdentityHashMap<Item, Entry> byItem = new IdentityHashMap<>();

        Inventory(int slots) {
            this.slots = slots;
        }

        void add(ItemStack stack) {
            var first = byItem.get(stack.getItem());
            // Merge common components, but bound the cost for inventories full of
            // unique named items. Unmerged entries are still counted at lookup.
            int comparisons = 0;
            for (var entry = first; entry != null && comparisons++ < 16; entry = entry.next) {
                if (ItemStack.isSameItemSameComponents(entry.example, stack)) {
                    entry.count += stack.getCount();
                    return;
                }
            }
            byItem.put(stack.getItem(), new Entry(stack, first));
        }

        int count(ItemStack wanted) {
            long count = 0;
            for (var entry = byItem.get(wanted.getItem()); entry != null; entry = entry.next) {
                if (ItemStack.isSameItemSameComponents(wanted, entry.example)) {
                    count += entry.count;
                }
            }
            return (int) Math.min(count, Integer.MAX_VALUE);
        }
    }

    private static final class Entry {
        private final ItemStack example;
        private final @Nullable Entry next;
        private long count;

        Entry(ItemStack stack, @Nullable Entry next) {
            this.example = stack.copy();
            this.next = next;
            this.count = stack.getCount();
        }
    }
}
