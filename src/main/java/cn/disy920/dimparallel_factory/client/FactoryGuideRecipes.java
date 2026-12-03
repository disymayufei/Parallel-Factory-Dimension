package cn.disy920.dimparallel_factory.client;

import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.ShapedRecipe;

public final class FactoryGuideRecipes {
    private static final String PREFIX = "dimparallel_factory:guide/";
    private static final Set<String> RECIPES = Set.of("spacetime_gear", "sending_terminal", "receiving_terminal",
        "dimensional_entanglement_chain", "biomass_capsule");
    private static final ResourceLocation TABLE = ResourceLocation.withDefaultNamespace("textures/gui/container/crafting_table.png");
    private static final int TOP = 100;

    private FactoryGuideRecipes() {}

    public static void draw(Component page, GuiGraphics g, int width, int mouseX, int mouseY) {
        String marker = page.getStyle().getInsertion();
        if (marker == null) {
            return;
        }
        String legacy = cn.disy920.dimparallel_factory.ModIdentity.LEGACY_ID + ":guide/";
        String prefix = marker.startsWith(legacy) ? legacy : PREFIX;
        if (!marker.startsWith(prefix)) {
            return;
        }
        String path = marker.substring(prefix.length());
        var client = Minecraft.getInstance();
        if (!RECIPES.contains(path) || client.level == null) {
            return;
        }
        int left = (width - 192) / 2 + 37;
        var holder = client.level.getRecipeManager().byKey(ResourceLocation.fromNamespaceAndPath("dimparallel_factory", path));
        if (holder.isEmpty() || !(holder.get().value() instanceof ShapedRecipe recipe)
                || recipe.getWidth() > 3 || recipe.getHeight() > 3) {
            g.drawWordWrap(client.font, Component.translatable("dimparallel_factory.guide.recipe_unavailable"), left, TOP, 110, 0x55443b);
            return;
        }

        g.blit(TABLE, left, TOP, 29, 16, 54, 54);
        g.blit(TABLE, left + 57, TOP + 18, 89, 34, 24, 18);
        g.blit(TABLE, left + 84, TOP + 14, 119, 30, 26, 26);
        ItemStack hovered = ItemStack.EMPTY;
        var ingredients = recipe.getIngredients();
        long cycle = client.level.getGameTime() / 30;
        for (int row = 0; row < recipe.getHeight(); row++) {
            for (int col = 0; col < recipe.getWidth(); col++) {
                ItemStack[] variants = ingredients.get(row * recipe.getWidth() + col).getItems();
                if (variants.length == 0) {
                    continue;
                }
                ItemStack stack = variants[Math.floorMod(cycle, variants.length)];
                int x = left + 18 * col + 1;
                int y = TOP + 18 * row + 1;
                if (drawStack(g, stack, x, y, mouseX, mouseY)) {
                    hovered = stack;
                }
            }
        }
        ItemStack result = recipe.getResultItem(client.level.registryAccess());
        if (drawStack(g, result, left + 89, TOP + 19, mouseX, mouseY)) {
            hovered = result;
        }
        if (!hovered.isEmpty()) {
            g.renderTooltip(client.font, hovered, mouseX, mouseY);
        }
    }

    private static boolean drawStack(GuiGraphics g, ItemStack stack, int x, int y, int mouseX, int mouseY) {
        g.renderItem(stack, x, y);
        g.renderItemDecorations(Minecraft.getInstance().font, stack, x, y);
        return mouseX >= x - 1 && mouseX < x + 17 && mouseY >= y - 1 && mouseY < y + 17;
    }
}
