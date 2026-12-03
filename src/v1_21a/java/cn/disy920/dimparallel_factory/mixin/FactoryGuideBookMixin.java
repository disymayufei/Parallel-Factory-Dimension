package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.client.FactoryGuideRecipes;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BookViewScreen.class)
abstract class FactoryGuideBookMixin {
    @Shadow private BookViewScreen.BookAccess bookAccess;
    @Shadow private int currentPage;

    @Inject(method = "render", at = @At("TAIL"))
    private void dimparallel_factory$drawGuideRecipe(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (bookAccess.getPage(currentPage) instanceof Component page) {
            FactoryGuideRecipes.draw(page, graphics, ((BookViewScreen)(Object)this).width, mouseX, mouseY);
        }
    }
}
