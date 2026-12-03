package cn.disy920.dimparallel_factory.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

final class FactoryMetrics {
    static final ResourceLocation WORKSHOP = ResourceLocation.fromNamespaceAndPath("dimparallel_factory","textures/gui/workshop.png");
    private FactoryMetrics() {}

    static void reading(GuiGraphics g, Font font, int left, int right, int y, String key, Component value) {
        g.fill(left, y, right, y+17, FactoryAdminStyle.active() ? 0xffdcc9e2 : 0xffded0ac);
        g.drawString(font, Component.translatable("gui.dimparallel_factory.creative." + key), left+5, y+4, 0xff35372f, false);
        g.drawString(font, value, right-5-font.width(value), y+4, 0xff35372f, false);
    }

    static void pressure(GuiGraphics g, Font font, int left, int right, int y, double ms) {
        g.fill(left, y, right, y+12, 0xff202923);
        for (int i = 0; i < 30; i++) {
            int color = ms >= i+1 || (i == 0 && ms > 0)
                ? 0xff000000 | Mth.hsvToRgb((29-i)/87f, .76f, .96f) : 0xff50594d;
            g.drawString(font, "|", left+(right-left)*(2*i+1)/60, y+1, color, false);
        }
    }
}
