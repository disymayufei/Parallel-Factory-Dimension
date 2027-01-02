package cn.disy920.dimparallel_factory.client;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import cn.disy920.dimparallel_factory.factory.console.FactoryGroupSnapshot;
import cn.disy920.dimparallel_factory.factory.permission.FactoryPermissions;

import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

public final class FactoryGroupScreen extends Screen {
    private FactoryGroupSnapshot data;
    private boolean members;
    private int page, pages, left, right, top;
    private List<String> rules = List.of();
    private String input = "";
    private String feedback = "";
    private EditBox box;

    final @Nullable FactoryConsoleScreen parent;
    private FactoryGroupScreen(FactoryGroupSnapshot data, @Nullable FactoryConsoleScreen parent) {
        super(Component.literal("工厂权限组"));
        this.data = data;
        this.parent = parent;
    }

    public static void open(FactoryGroupSnapshot data) {
        var mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        if (mc.screen instanceof FactoryGroupScreen screen && screen.data.dimension().equals(data.dimension())
                && screen.data.group().equals(data.group())) {
            screen.data = data;
            screen.input = "";
            screen.feedback = "";
            screen.rebuildWidgets();
        } else {
            mc.setScreen(new FactoryGroupScreen(data, FactoryGuiClient.consoleParent(mc.screen)));
        }
    }

    private void send(String args) {
        String command = "factory manage " + data.dimension() + " group " + args;
        if (command.length() > 256) {
            feedback = "名单过长，请分批加入";
        } else if (minecraft.player != null) {
            FactoryConsoleScreen.command(parent, command);
        }
    }

    private MechanicalButton button(int x, int y, int w, String label, Runnable action) {
        return addRenderableWidget(new MechanicalButton(Button.builder(Component.literal(label), b -> action.run()).bounds(x, y, w, 20)));
    }

    private void input(int y, String hint, int limit) {
        box = addRenderableWidget(new EditBox(font, left, y, right - left - 84, 20, Component.literal(hint)));
        box.setHint(Component.literal(hint));
        box.setMaxLength(limit);
        box.setValue(input);
        box.setResponder(s -> input = s);
    }

    @Override
    protected void init() {
        left = Math.max(10, (width - 480) / 2);
        right = width - left;
        boolean index = data.group().isEmpty();
        String group = StringArgumentType.escapeIfRequired(data.group());
        top = 61;
        if (index) {
            input(34, "新权限组名称", 32);
            button(right - 80, 34, 80, "创建权限组", () -> {
                String name = input.strip();
                if (name.isEmpty()) {
                    feedback = "请填写组名";
                } else if (data.names().contains(name)) {
                    feedback = "组名已存在";
                } else {
                    send("create " + StringArgumentType.escapeIfRequired(name) + " gui");
                }
            });
        } else {
            button(left, 34, 65, "组权限", () -> tab(false)).selected(!members).active = members;
            button(left + 69, 34, 86, "组员 (" + data.members().size() + ")", () -> tab(true)).selected(members).active = !members;
            button(right - 66, 34, 66, "删除此组", () -> minecraft.setScreen(new DeleteConfirmation(this, group)));
            if (members) {
                input(60, "玩家名或 UUID，多人用逗号分隔", 256);
                button(right - 80, 60, 80, "加入组员", () -> {
                    String value = input.strip();
                    if (value.isEmpty()) {
                        feedback = "请填写玩家名或 UUID";
                    } else {
                        send("add " + group + " " + StringArgumentType.escapeIfRequired(value) + " gui");
                    }
                });
                top = 87;
            }
        }
        rules = index || members ? List.of() : FactoryPermissions.individualPlayerPermissions().stream()
            .filter(rule -> !PublicFactory.ID.equals(data.dimension()) || !PublicFactory.fixed(rule))
            .sorted().toList();
        int size = index ? data.names().size() : members ? data.members().size() : rules.size();
        int rows = Math.max(1, (height - top - 31) / 23);
        pages = Math.max(1, (size + rows - 1) / rows);
        page = Math.clamp(page, 0, pages - 1);
        for (int i = page * rows; i < Math.min(size, (page + 1) * rows); i++) {
            int y = top + (i % rows) * 23;
            if (index) {
                String name = data.names().get(i);
                button(left, y, right - left, name, () -> send("gui " + StringArgumentType.escapeIfRequired(name)));
            } else if (members) {
                var member = data.members().get(i);
                button(right - 66, y, 66, "移出组", () -> send("remove " + group + " " + member.id() + " gui"));
            } else {
                String permission = rules.get(i);
                Boolean value = data.rules().get(permission);
                String next = value == null ? "true" : value ? "false" : "inherit";
                var label = FactoryPermissionScreen.ruleLabel(value);
                addRenderableWidget(new MechanicalButton(Button.builder(label, b -> send("set " + group + " " + permission + " " + next + " gui"))
                    .bounds(right - 70, y, 70, 20)).selected(value != null));
            }
        }
        button(left, height - 26, 62, "返回", this::onClose);
        button(right - 114, height - 26, 55, "上一页", () -> turn(-1)).active = page > 0;
        button(right - 55, height - 26, 55, "下一页", () -> turn(1)).active = page + 1 < pages;
    }

    private void tab(boolean showMembers) {
        members = showMembers;
        input = "";
        feedback = "";
        page = 0;
        rebuildWidgets();
    }

    private void turn(int delta) {
        if (page + delta < 0 || page + delta >= pages) {
            return;
        }
        page += delta;
        rebuildWidgets();
    }

    @Override
    public void tick() {
        if (parent != null) {
            parent.verifyViewer();
        }
    }

    @Override
    public void onClose() {
        if (parent == null) {
            super.onClose();
        }
        if (minecraft.player == null) {
            return;
        }
        if (data.group().isEmpty()) {
            FactoryConsoleScreen.command(parent, "factory gui " + data.dimension() + " public");
        } else {
            send("gui");
        }
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0) {
            return super.mouseScrolled(x, y, horizontal, vertical);
        }
        turn(vertical > 0 ? -1 : 1);
        return true;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        String heading = data.group().isEmpty() ? "工厂权限组" : "权限组 · " + data.group();
        if (parent != null && parent.delegated()) {
            heading = parent.adminLabel() + " · " + heading;
        }
        g.drawString(font, font.plainSubstrByWidth(heading,right-left), left, 14, 0xffe9def5);
        String footer = feedback.isEmpty() ? (page + 1) + " / " + pages : feedback;
        g.drawString(font, font.plainSubstrByWidth(footer, right - left - 186), left + 66, height - 20, 0xffddd4ed);
        int rows = Math.max(1, (height - top - 31) / 23);
        int size = data.group().isEmpty() ? data.names().size() : members ? data.members().size() : rules.size();
        if (size == 0) {
            g.drawCenteredString(font, members ? "本组暂无组员" : "尚未创建权限组", width / 2, top + 5, 0xffdddddd);
        }
        if (data.group().isEmpty()) {
            return;
        }
        for (int i = page * rows; i < Math.min(size, (page + 1) * rows); i++) {
            int y = top + (i % rows) * 23;
            g.fill(left, y, right - 74, y + 20, 0xc026222e);
            String label;
            int x = left + 4;
            if (members) {
                label = data.members().get(i).label();
            } else {
                String rule = rules.get(i);
                g.renderItem(new ItemStack(FactoryPermissionScreen.icon(rule)), left + 3, y + 2);
                x += 20;
                label = Component.translatable("dimparallel_factory.permission." + rule).getString();
            }
            int available = right - 78 - x;
            g.drawString(font, font.plainSubstrByWidth(label, available), x, y + 6, 0xffffffff);
            if (mx >= left && mx < right - 74 && my >= y && my < y + 20 && font.width(label) > available) {
                g.renderTooltip(font, Component.literal(label), mx, my);
            }
        }
    }
    static final class DeleteConfirmation extends ConfirmScreen {
        final FactoryGroupScreen groups;
        DeleteConfirmation(FactoryGroupScreen groups, String group) {
            super(yes -> {
                var mc = Minecraft.getInstance();
                mc.setScreen(groups);
                if (yes) {
                    groups.send("delete " + group + " gui");
                }
            }, Component.literal("删除「" + groups.data.group() + "」？"), Component.literal("删除后，所有组员将失去本组提供的权限设置。"));
            this.groups = groups;
        }

        @Override
        protected void addButtons(int y) {
            addExitButton(new MechanicalButton(Button.builder(yesButton, b -> callback.accept(true)).bounds(width/2-155,y,150,20)));
            addExitButton(new MechanicalButton(Button.builder(noButton, b -> callback.accept(false)).bounds(width/2+5,y,150,20)));
        }

        @Override
        public void tick() {
            if (groups.parent != null) {
                groups.parent.verifyViewer();
            }
        }

        @Override
        public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
            if (groups.parent == null || !groups.parent.delegated()) { super.renderBackground(g,mx,my,partial); return; }
            FactoryAdminStyle.panel(g,groups.left,groups.right,height);
            g.drawString(font,groups.parent.adminLabel(),groups.left+5,12,FactoryAdminStyle.TEXT);
        }
    }
    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        if (parent != null && parent.delegated()) {
            FactoryAdminStyle.panel(g, left, right, height);
        } else {
            super.renderBackground(g, mx, my, partial);
        }
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
