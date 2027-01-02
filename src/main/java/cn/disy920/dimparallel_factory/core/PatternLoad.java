package cn.disy920.dimparallel_factory.core;

import java.util.function.Supplier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** Pattern Schematics hands the stack and template between injected callbacks of a single load. */
public final class PatternLoad {
    private static final ThreadLocal<PatternLoad> CURRENT = new ThreadLocal<>();
    public ItemStack lastThreadStack;
    public StructureTemplate lastThreadStructureTemplate;

    private PatternLoad() {}

    public static PatternLoad current() {
        return CURRENT.get();
    }

    public static <T> T during(Supplier<T> load) {
        var previous = CURRENT.get();
        CURRENT.set(new PatternLoad());
        try {
            return load.get();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }
}
