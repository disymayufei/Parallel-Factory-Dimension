package cn.disy920.dimparallel_factory.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

final class FactoryAdminStyle {
    static final int FRAME = 0xff24172c, BODY = 0xff382b40, LIP = 0xffac79ba;
    static final int HEADER_TOP = 0xff925a9d, HEADER_BOTTOM = 0xff643c76, TEXT = 0xffffefff;

    private FactoryAdminStyle() {}

    static boolean active() {
        var screen = Minecraft.getInstance().screen;
        if (screen instanceof CreativeGearScreen || screen instanceof FactoryLoadScreen load && load.admin) {
            return true;
        }
        var parent = FactoryGuiClient.consoleParent(screen);
        return parent != null && parent.delegated();
    }

    static void panel(GuiGraphics g, int left, int right, int height) {
        g.fill(left-7,2,right+7,height-2,FRAME);
        g.fill(left-5,4,right+5,height-4,BODY);
        g.fillGradient(left-5,4,right+5,28,HEADER_TOP,HEADER_BOTTOM);
        g.hLine(left-5,right+4,28,LIP);
        g.hLine(left-5,right+4,height-29,0xff705377);
    }
}
