package cn.disy920.dimparallel_factory.client;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;

/** 铆接金属面板按钮。输入、音效、提示和旁白沿用原版按钮的处理方式。 */
class MechanicalButton extends Button {
    private record Finish(int lip, int face, int bottom, int shadow, int rivet, int lettering) {}
    private static final Finish STEEL = new Finish(0xffab9979, 0xff585b58, 0xff404444, 0xff282929, 0xffcaa36c, 0xfff4e9ce);
    private static final Finish POLISHED = new Finish(0xffffdf9a, 0xff8a7251, 0xff695640, 0xff43382d, 0xffffd280, 0xfffff5df);
    private static final Finish RECESSED = new Finish(0xff302b24, 0xff433d33, 0xff4e493c, 0xff977d55, 0xffa68c60, 0xffdbcba9);
    private static final Finish INACTIVE = new Finish(0xff595951, 0xff3c3f3d, 0xff373a38, 0xff282a28, 0xff69695e, 0xffa4a499);
    private static final Finish AMETHYST = new Finish(0xffae84bb, 0xff705577, 0xff533c5f, 0xff322638, 0xffdfb4e5, 0xfff7eafa);
    private static final Finish AMETHYST_HOVER = new Finish(0xfff3d4fb, 0xff9771a5, 0xff765281, 0xff4f3658, 0xfff4c8ff, 0xffffffff);
    private static final Finish AMETHYST_SELECTED = new Finish(0xff302038, 0xff493452, 0xff563a61, 0xffa77ab2, 0xffd29dd9, 0xfff0d4f5);
    private static final Finish AMETHYST_DISABLED = new Finish(0xff695870, 0xff44384b, 0xff392d3f, 0xff2b222f, 0xff8c7195, 0xffc0adc5);
    private boolean selected;
    private long pressedUntil;

    MechanicalButton(Button.Builder builder) { super(builder); }

    MechanicalButton selected(boolean value) {
        selected = value;
        return this;
    }

    @Override
    public void onPress() {
        pressedUntil = Util.getMillis() + 130;
        super.onPress();
    }

    @Override
    protected final void renderWidget(GuiGraphics g, int mx, int my, float partialTick) {
        boolean inset = selected || (active && Util.getMillis() < pressedUntil);
        boolean keyboardFocus = isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard();
        boolean highlighted = (active || selected) && (isHovered() || keyboardFocus);
        boolean purple = FactoryAdminStyle.active();
        Finish finish = purple
            ? (inset ? AMETHYST_SELECTED : !active ? AMETHYST_DISABLED : highlighted ? AMETHYST_HOVER : AMETHYST)
            : (inset ? RECESSED : !active ? INACTIVE : highlighted ? POLISHED : STEEL);
        int x = getX(), y = getY(), w = getWidth(), h = getHeight();
        g.fill(x, y+1, x+w, y+h-1, 0xff211e19);
        g.fill(x+1, y, x+w-1, y+h, 0xff211e19);
        g.fillGradient(x+2, y+2, x+w-2, y+h-2, finish.face(), finish.bottom());
        g.hLine(x+2, x+w-3, y+1, finish.lip());
        g.vLine(x+1, y+1, y+h-2, finish.lip());
        g.hLine(x+2, x+w-3, y+h-2, finish.shadow());
        g.vLine(x+w-2, y+1, y+h-2, finish.shadow());
        if (highlighted) {
            g.hLine(x+3, x+w-4, inset ? y+h-3 : y+2, purple ? 0xffffdfff : 0xffffd789);
        }
        if (w >= 44) {
            rivet(g, x+4, y+h/2-1, finish.rivet());
            rivet(g, x+w-7, y+h/2-1, finish.rivet());
        }
        g.pose().pushPose();
        if (inset) {
            g.pose().translate(0, 1, 0);
        }
        drawContents(g, finish.lettering(), highlighted);
        g.pose().popPose();
    }

    protected void drawContents(GuiGraphics g, int textColor, boolean highlighted) {
        renderScrollingString(g, Minecraft.getInstance().font, getWidth() >= 44 ? 8 : 3, textColor);
    }

    private static void rivet(GuiGraphics g, int x, int y, int brass) {
        g.fill(x, y, x+3, y+3, 0xff2c271f);
        g.fill(x, y, x+2, y+2, brass);
        g.fill(x+1, y+1, x+2, y+2, 0xff5b4b37);
    }
}
