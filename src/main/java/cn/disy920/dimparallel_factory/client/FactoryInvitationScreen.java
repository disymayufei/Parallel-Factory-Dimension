package cn.disy920.dimparallel_factory.client;

import cn.disy920.dimparallel_factory.factory.console.FactoryInbox.Invitation;
import cn.disy920.dimparallel_factory.factory.console.FactoryInviteRequest;
import cn.disy920.dimparallel_factory.factory.console.FactoryInviteRequest.Action;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.SkullBlockEntity;

public final class FactoryInvitationScreen extends Screen {
    private static final ResourceLocation PANEL = ResourceLocation.withDefaultNamespace("popup/background");
    private static final ResourceLocation NOTICE = ResourceLocation.withDefaultNamespace("icon/unseen_notification");
    private static final ResourceLocation ACCEPT = ResourceLocation.withDefaultNamespace("pending_invite/accept");
    private static final ResourceLocation ACCEPT_HOVER = ResourceLocation.withDefaultNamespace("pending_invite/accept_highlighted");
    private static final int ROW = 34;
    final FactoryConsoleScreen parent;
    private List<Invitation> invitations;
    private final Map<UUID, CompletableFuture<PlayerSkin>> skins = new HashMap<>();
    private int first, capacity, left, right, top, bottom;
    private String feedback = "";

    FactoryInvitationScreen(FactoryConsoleScreen parent, List<Invitation> invitations) {
        super(Component.literal("工厂邀请"));
        this.parent = parent;
        this.invitations = invitations;
    }

    @FunctionalInterface
    private interface Icon { void draw(GuiGraphics g, int x, int y, boolean hovered); }

    private static Button icon(int x, int y, int size, String label, Icon icon, Runnable click) {
        var message = Component.literal(label);
        var button = new MechanicalButton(Button.builder(message, b -> click.run()).bounds(x, y, size, size)) {
            @Override
            protected void drawContents(GuiGraphics g, int textColor, boolean highlighted) {
                icon.draw(g, getX(), getY(), highlighted);
            }
        };
        button.setTooltip(Tooltip.create(message));
        return button;
    }

    static Button indicator(int x, int y, Runnable open) {
        return icon(x,y,18,"有新的邀请",(g,left,top,hovered) -> {
            // 原版红色通知徽标带有一个点；绘制时让点位于竖线上方。
            g.pose().pushPose();
            g.pose().translate(left + 14, top + 14, 0);
            g.pose().scale(-1, -1, 1);
            g.blitSprite(NOTICE, 0, 0, 10, 10);
            g.pose().popPose();
        },open);
    }

    void update(List<Invitation> updated, String result) {
        invitations = updated;
        feedback = result;
        rebuildWidgets();
    }

    @Override
    protected void init() {
        int widthUsed = Math.min(316, width - 16);
        left = (width - widthUsed) / 2;
        right = left + widthUsed;
        capacity = Math.max(1, Math.min(5, (height - 76) / ROW));
        int visible = Math.clamp(invitations.size(), 1, capacity);
        top = (height - 55 - visible * ROW) / 2;
        bottom = top + 55 + visible * ROW;
        first = Math.clamp(first, 0, Math.max(0, invitations.size() - capacity));
        for (int i = first; i < Math.min(first + capacity, invitations.size()); i++) {
            var invite = invitations.get(i);
            int y = rowY(i) + 6;
            addRenderableWidget(icon(right - 55, y, 20, "同意", (g,x,yy,hover) ->
                g.blitSprite(hover ? ACCEPT_HOVER : ACCEPT, x+1, yy+1, 18, 18),
                () -> respond(invite, Action.ACCEPT)));
            addRenderableWidget(icon(right - 31, y, 20, "拒绝", (g,x,yy,hover) ->
                g.renderItem(Items.BARRIER.getDefaultInstance(), x+2, yy+2),
                () -> respond(invite, Action.DECLINE)));
        }
        addRenderableWidget(new MechanicalButton(Button.builder(Component.literal("返回"), b -> onClose()).bounds(right-59,bottom-25,48,18)));
    }

    private void respond(Invitation invite, Action action) {
        parent.invite(new FactoryInviteRequest(action, parent.subjectId(), List.of(invite.dimension())));
    }

    private int rowY(int index) { return top + 24 + (index-first)*ROW; }

    private PlayerSkin skin(Invitation invite) {
        var online = minecraft.getConnection().getPlayerInfo(invite.sender());
        if (online != null) {
            return online.getSkin();
        }
        var fallback = DefaultPlayerSkin.get(invite.sender());
        return skins.computeIfAbsent(invite.sender(), id -> SkullBlockEntity.fetchGameProfile(id)
            .thenCompose(profile -> profile.map(minecraft.getSkinManager()::getOrLoad)
                .orElseGet(() -> CompletableFuture.completedFuture(fallback)))
            .exceptionally(error -> fallback)).getNow(fallback);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        parent.render(g, -1, -1, partial);
        // 原版分别批量绘制文本和精灵纹理。先完成背景绘制，再将弹窗置于控制台控件和物品图标前方，避免被遮挡。
        g.flush();
        g.pose().pushPose();
        g.pose().translate(0, 0, 250);
        g.fill(0, 0, width, height, 0x99000000);
        if (parent.delegated()) {
            g.fill(left, top, right, bottom, FactoryAdminStyle.LIP);
            g.fill(left+1, top+1, right-1, bottom-1, FactoryAdminStyle.BODY);
            g.fillGradient(left+1, top+1, right-1, top+22, FactoryAdminStyle.HEADER_TOP, FactoryAdminStyle.HEADER_BOTTOM);
            g.drawString(font, parent.adminLabel(), right-10-font.width(parent.adminLabel()), top+9, FactoryAdminStyle.TEXT);
        } else {
            g.blitSprite(PANEL, left, top, right-left, bottom-top);
        }
        g.drawString(font, title, left+11, top+9, 0xffffffff);
        if (invitations.isEmpty()) {
            g.drawCenteredString(font, "暂无待处理邀请", width/2, top+35, 0xffc6c6c6);
        }
        Component tooltip = null;
        for (int i = first; i < Math.min(first + capacity, invitations.size()); i++) {
            var invite = invitations.get(i);
            int y = rowY(i), x = left + 42;
            g.fill(left+8, y, right-8, y+ROW-2, parent.delegated() ? 0xff4b3653 : 0xff282828);
            PlayerFaceRenderer.draw(g, skin(invite), left+13, y+5, 22);
            int textWidth = right - 59 - x;
            g.drawString(font, font.plainSubstrByWidth(invite.senderName(), textWidth), x, y+4, 0xffffffff);
            g.pose().pushPose();
            g.pose().translate(x, y+19, 0);
            g.pose().scale(.85f,.85f,1);
            String shortText = font.plainSubstrByWidth(invite.description(), (int)(textWidth/.85f));
            g.drawString(font, shortText, 0, 0, 0xffbbbbbb, false);
            g.pose().popPose();
            if (!shortText.equals(invite.description()) && mouseX >= x && mouseX < right-57 && mouseY >= y && mouseY < y+ROW) {
                tooltip = Component.literal(invite.description());
            }
        }
        String footer = feedback.isEmpty() && invitations.size()>capacity ? "滚轮浏览" : feedback;
        g.drawString(font, font.plainSubstrByWidth(footer, right-left-76), left+10, bottom-19, 0xffcccccc);
        super.render(g, mouseX, mouseY, partial);
        if (tooltip != null) {
            g.renderTooltip(font, tooltip, mouseX, mouseY);
        }
        g.flush();
        g.pose().popPose();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0) {
            return false;
        }
        first -= (int)Math.signum(vertical);
        rebuildWidgets();
        return true;
    }

    @Override
    public void renderBackground(GuiGraphics g, int x, int y, float partial) {}

    @Override
    public void tick() { parent.tick(); }

    @Override
    public void onClose() { minecraft.setScreen(parent); }

    @Override
    public boolean isPauseScreen() { return false; }
}
