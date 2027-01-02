package cn.disy920.dimparallel_factory.core;

import java.lang.ref.WeakReference;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * A single printer's last encoded display list. Photomancy retains the same
 * immutable list of BudgetLine records only if it has just recomputed the
 * budget and found no difference. Check the mutable item values separately.
 */
public final class FilmBudgetEncoding {
    public interface Line {
        ItemStack item();
    }

    private final WeakReference<HolderLookup.Provider> registry;
    private final List<?> lines;
    private final ItemStack[] items;
    private final ListTag encoded;

    private FilmBudgetEncoding(HolderLookup.Provider registry, List<?> lines, ItemStack[] items, ListTag encoded) {
        this.registry = new WeakReference<>(registry);
        this.lines = lines;
        this.items = items;
        // The printer owns this private tag. Its public materialSnapshot()
        // getter already copies it. Rebuilding CompoundTag maps on copy can
        // change key iteration order and thus the upstream serialized hash.
        this.encoded = encoded;
    }

    public static @Nullable FilmBudgetEncoding capture(HolderLookup.Provider registry, List<?> lines, ListTag encoded) {
        if (lines.size() < 3 || lines.size() > 256 || lines.size() != encoded.size()) {
            return null;
        }
        ItemStack[] items = new ItemStack[lines.size()];
        for (int i = 0; i < items.length; i++) {
            if (!(lines.get(i) instanceof Line line) || line.item().isEmpty()) {
                return null;
            }
            items[i] = line.item().copy();
        }
        return new FilmBudgetEncoding(registry, lines, items, encoded);
    }

    public @Nullable ListTag encodedIfUnchanged(HolderLookup.Provider provider, List<?> current) {
        if (current != lines || current.size() != items.length || !registry.refersTo(provider)) {
            return null;
        }
        for (int i = 0; i < items.length; i++) {
            ItemStack before = items[i];
            ItemStack now = ((Line) current.get(i)).item();
            if (before.getItem() != now.getItem() || before.getCount() != now.getCount()
                    || !before.getComponents().equals(now.getComponents())) {
                return null;
            }
        }
        return encoded;
    }
}
