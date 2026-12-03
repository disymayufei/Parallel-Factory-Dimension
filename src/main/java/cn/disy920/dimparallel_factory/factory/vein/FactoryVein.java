package cn.disy920.dimparallel_factory.factory.vein;

import cn.disy920.dimparallel_factory.factory.FactoryTerrain;

import java.util.Locale;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeManager;

public enum FactoryVein {
    COAL("煤", 1, 0x646363), WATER("地下水源", 1, 0x358ed4),
    IRON("铁", 2, 0xc6aba0), COPPER("铜", 2, 0xd58253), ZINC("锌", 2, 0x9ab19d),
    REDSTONE("红石", 3, 0xc4473d), LAPIS("青金石", 3, 0x4771c5), GOLD("金", 3, 0xffce55),
    EMERALD("绿宝石", 4, 0x39cb89), DIAMOND("钻石", 6, 0x73e1e0),
    HARDENED_DIAMOND("硬化钻石", 8, 0xa28ddf),
    TUFF("紧实凝灰岩", 2, 0x758276);

    public static final int BUDGET = 10;
    public final String label;
    public final int cost, color;
    public final ResourceLocation recipe;

    FactoryVein(String label, int cost, int color) {
        this.label = label;
        this.cost = cost;
        this.color = color | 0xff000000;
        this.recipe = ResourceLocation.fromNamespaceAndPath("createoreexcavation", "ore_vein_type/" + name().toLowerCase(Locale.ROOT));
    }

    public boolean availableIn(RecipeManager recipes) {
        return recipes.byKey(recipe).isPresent();
    }

    public static int remaining(Map<Integer, FactoryVein> sites) {
        return BUDGET - sites.values().stream().mapToInt(v -> v.cost).sum();
    }

    // 格子编号按行从北向南排列，左上角对应区块 (-8, -8)。
    public static int cell(int x, int z) {
        return FactoryTerrain.containsChunk(x, z) ? (z + 8) * 16 + x + 8 : -1;
    }

    public static int x(int cell) { return cell % 16 - 8; }

    public static int z(int cell) { return cell / 16 - 8; }
}
