package cn.disy920.dimparallel_factory.client;

import cn.disy920.dimparallel_factory.factory.console.FactoryGroupSnapshot;
import cn.disy920.dimparallel_factory.factory.console.FactoryGuiSnapshot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/** 客户端显示经服务端授权的快照，修改通过现有服务端命令提交。 */
public final class FactoryPermissionScreen extends Screen {
    private static final int ROW_HEIGHT = 23;
    private boolean searchOpen;
    private int left, right, pageCount;
    private Button previous, next;
    private FactoryGuiSnapshot snapshot;
    private EditBox targetBox, searchBox;
    private String search = "", message = "";
    private int page;
    private final List<Button> rowButtons = new ArrayList<>();
    private List<FactoryGuiSnapshot.Entry> visibleRows = List.of();

    final @Nullable FactoryConsoleScreen parent;
    FactoryPermissionScreen(FactoryGuiSnapshot snapshot, @Nullable FactoryConsoleScreen parent) {
        super(Component.literal("工厂权限"));
        this.snapshot = snapshot;
        this.parent = parent;
    }

    @Override
    public void tick() {
        if (parent != null) {
            parent.verifyViewer();
        }
    }

    @Override
    public void onClose() { minecraft.setScreen(parent); }

    public boolean sameTarget(FactoryGuiSnapshot other) {
        return snapshot.dimension().equals(other.dimension()) && Objects.equals(snapshot.target(), other.target());
    }

    public void update(FactoryGuiSnapshot updated) {
        snapshot = updated;
        message = "已从服务器刷新";
        rebuildRows();
    }

    @Override
    protected void init() {
        left = Math.max(10, (width - 480) / 2);
        right = width - left;
        boolean groups = minecraft.getConnection() != null && net.neoforged.neoforge.network.registration.NetworkRegistry
            .hasChannel(minecraft.getConnection(), FactoryGroupSnapshot.TYPE.id());
        int inputWidth = right - left - (groups ? 193 : 138);
        targetBox = addRenderableWidget(new EditBox(font, left, 34, inputWidth, 20, Component.literal("玩家名或 UUID")));
        targetBox.setMaxLength(36);
        targetBox.setHint(Component.literal("在线玩家名或 UUID"));
        if (snapshot.target() != null) {
            targetBox.setValue(snapshot.target().toString());
        }
        if (groups) {
            addRenderableWidget(new MechanicalButton(Button.builder(Component.literal("权限组"), button ->
                FactoryConsoleScreen.command(parent, "factory manage " + snapshot.dimension() + " group gui"))
                .bounds(right - 189, 34, 51, 20)));
        }
        addRenderableWidget(new MechanicalButton(Button.builder(Component.literal("选择玩家"), button -> requestPlayer())
            .bounds(right - 134, 34, 65, 20)));
        addRenderableWidget(new MechanicalButton(Button.builder(Component.literal("公共权限"), button -> request("public"))
            .bounds(right - 65, 34, 65, 20)).selected(snapshot.target() == null));
        searchBox = addRenderableWidget(new EditBox(font, left, 60, right - left, 20, Component.literal("搜索权限")));
        searchBox.setMaxLength(64); searchBox.setValue(search);
        searchBox.visible = searchOpen;
        searchBox.setHint(Component.literal("搜索权限名或说明"));
        searchBox.setResponder(value -> { search = value; page = 0; rebuildRows(); });
        addRenderableWidget(new MechanicalButton(Button.builder(searchToggleLabel(), button -> {
            searchOpen = !searchOpen;
            searchBox.visible = searchOpen;
            button.setMessage(searchToggleLabel());
            ((MechanicalButton)button).selected(searchOpen);
            if (!searchOpen && !search.isEmpty()) {
                searchBox.setValue("");
            } else {
                rebuildRows();
            }
        }).bounds(right - 172, height - 26, 56, 20)).selected(searchOpen));
        previous = addRenderableWidget(new MechanicalButton(Button.builder(Component.literal("上一页"), button -> turnPage(-1))
            .bounds(right - 112, height - 26, 54, 20)));
        next = addRenderableWidget(new MechanicalButton(Button.builder(Component.literal("下一页"), button -> turnPage(1))
            .bounds(right - 54, height - 26, 54, 20)));
        rebuildRows();
    }

    private void requestPlayer() {
        String value = targetBox.getValue().trim();
        try { value = UUID.fromString(value).toString(); }
        catch (IllegalArgumentException ignored) {
            if (!value.matches("[A-Za-z0-9_]{1,16}") || value.equalsIgnoreCase("public")) {
                message = "请输入在线玩家名或 UUID"; return;
            }
        }
        request(value);
    }

    private Component searchToggleLabel() {
        return Component.literal(searchOpen ? "收起搜索" : "搜索");
    }

    private int listTop() {
        return searchOpen ? 87 : 61;
    }

    private void request(String target) {
        if (minecraft != null && minecraft.player != null) {
            FactoryConsoleScreen.command(parent, "factory gui " + snapshot.dimension() + " " + target);
        }
    }

    private void turnPage(int direction) {
        int destination = page + direction;
        if (destination >= 0 && destination < pageCount) {
            page = destination;
            rebuildRows();
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (vertical == 0) {
            return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
        }
        turnPage(vertical > 0 ? -1 : 1);
        return true;
    }

    private void rebuildRows() {
        if (minecraft == null) {
            return;
        }
        for (var button : rowButtons) removeWidget(button);
        rowButtons.clear();
        String query = search.toLowerCase(Locale.ROOT);
        var filtered = snapshot.entries().stream().filter(entry -> entry.permission().toLowerCase(Locale.ROOT).contains(query)
            || description(entry).getString().toLowerCase(Locale.ROOT).contains(query)).toList();
        int pageSize = Math.max(1, (height - listTop() - 30) / ROW_HEIGHT);
        int maxPage = Math.max(0, (filtered.size() - 1) / pageSize);
        page = Math.max(0, Math.min(page, maxPage));
        pageCount = maxPage + 1;
        previous.active = page > 0;
        next.active = page < maxPage;
        int from = page * pageSize;
        visibleRows = filtered.subList(from, Math.min(filtered.size(), from + pageSize));
        for (int i=0;i<visibleRows.size();i++) {
            var entry = visibleRows.get(i);
            var label = effectiveLabel(entry, snapshot.target() == null);
            var button = addRenderableWidget(new MechanicalButton(Button.builder(label, unused -> change(entry))
                .bounds(right - 90, listTop() + i * ROW_HEIGHT, 90, 20)).selected(entry.source().equals(snapshot.target() == null ? "PUBLIC" : "EXPLICIT")));
            if (entry.source().equals("OWNER")) {
                button.active = false;
            }
            rowButtons.add(button);
        }
    }

    static Component ruleLabel(Boolean value) {
        if (value == null) {
            return Component.literal("继承").withStyle(ChatFormatting.AQUA);
        }
        return Component.literal(value ? "许可" : "拒绝").withStyle(value ? ChatFormatting.GREEN : ChatFormatting.RED);
    }

    static Component effectiveLabel(FactoryGuiSnapshot.Entry entry, boolean publicRules) {
        if (entry.source().equals("OWNER")) {
            return Component.literal("许可（主人）").withStyle(ChatFormatting.GREEN);
        }
        if (entry.source().equals(publicRules ? "PUBLIC" : "EXPLICIT")) {
            return ruleLabel(entry.allowed());
        }
        String result = entry.allowed() ? "许可" : "拒绝";
        String text = entry.source().equals("GROUP") ? "组内" + result : "默认（" + result + "）";
        return Component.literal(text).withStyle(ChatFormatting.AQUA);
    }

    private void change(FactoryGuiSnapshot.Entry entry) {
        if (minecraft == null || minecraft.player == null) {
            return;
        }
        String command = "factory manage " + snapshot.dimension() + " ";
        if (snapshot.target() == null) {
            String next = !entry.source().equals("PUBLIC") ? "true" : entry.allowed() ? "false" : "inherit";
            command += "public " + entry.permission() + " " + next;
        } else {
            String next = !entry.source().equals("EXPLICIT") ? "true" : entry.allowed() ? "false" : "inherit";
            command += "permission " + snapshot.target() + " " + entry.permission() + " " + next;
        }
        FactoryConsoleScreen.command(parent, command + " gui");
    }

    private Component description(FactoryGuiSnapshot.Entry entry) {
        return Component.translatableWithFallback("dimparallel_factory.permission." + entry.permission(), entry.permission());
    }

    static Item icon(String permission) {
        return switch (permission) {
            case "place_block" -> Items.GRASS_BLOCK; case "break_block" -> Items.DIAMOND_PICKAXE;
            case "container" -> Items.CHEST; case "door" -> Items.OAK_DOOR; case "redstone" -> Items.REDSTONE;
            case "teleport", "cmd_tp" -> Items.ENDER_PEARL; case "admin" -> Items.COMMAND_BLOCK;
            case "explosion", "prime_tnt" -> Items.TNT; case "pvp" -> Items.IRON_SWORD;
            case "sable_punch", "sable_gizmo" -> Items.PISTON;
            case "allay" -> Items.ALLAY_SPAWN_EGG; case "anvil" -> Items.ANVIL;
            case "armor_stand" -> Items.ARMOR_STAND; case "attack_animal", "feed_animal" -> Items.COW_SPAWN_EGG;
            case "attack_entity" -> Items.IRON_AXE; case "attack_monster" -> Items.ZOMBIE_SPAWN_EGG;
            case "attack_villager" -> Items.VILLAGER_SPAWN_EGG; case "beacon" -> Items.BEACON;
            case "bed" -> Items.RED_BED; case "break_turtle_egg" -> Items.TURTLE_EGG;
            case "cake" -> Items.CAKE; case "cauldron", "consumptively_extinguish" -> Items.CAULDRON;
            case "copper" -> Items.COPPER_BLOCK; case "dispenser" -> Items.DISPENSER;
            case "dragon_destroy", "dragon_egg" -> Items.DRAGON_EGG; case "drop_item", "pickup_item" -> Items.HOPPER;
            case "dye" -> Items.BLUE_DYE; case "edit_sign" -> Items.OAK_SIGN;
            case "falling_block" -> Items.SAND; case "farmland_destroy" -> Items.FARMLAND;
            case "fire_spreading" -> Items.FLINT_AND_STEEL; case "fish" -> Items.FISHING_ROD;
            case "fluid" -> Items.WATER_BUCKET; case "glowing" -> Items.GLOWSTONE_DUST;
            case "honey" -> Items.HONEY_BOTTLE; case "horse" -> Items.SADDLE;
            case "item_frame" -> Items.ITEM_FRAME; case "leash" -> Items.LEAD;
            case "move" -> Items.LEATHER_BOOTS; case "nametag" -> Items.NAME_TAG;
            case "natural_monster_spawn" -> Items.ZOMBIE_SPAWN_EGG;
            case "natural_creature_spawn" -> Items.COW_SPAWN_EGG;
            case "note" -> Items.NOTE_BLOCK; case "pick_berries" -> Items.SWEET_BERRIES;
            case "piston" -> Items.STICKY_PISTON; case "raid" -> Items.CROSSBOW;
            case "respawn_anchor" -> Items.RESPAWN_ANCHOR; case "sculk_spread" -> Items.SCULK;
            case "shear" -> Items.SHEARS; case "shoot" -> Items.BOW;
            case "strip_log" -> Items.IRON_AXE; case "take_book" -> Items.LECTERN;
            case "bind_terminal" -> cn.disy920.dimparallel_factory.DimParallelMod.DIMENSIONAL_ENTANGLEMENT_CHAIN.get();
            case "use_block" -> Items.CRAFTING_TABLE; case "use_bone_meal" -> Items.BONE_MEAL;
            case "use_campfire" -> Items.CAMPFIRE; case "use_dirt" -> Items.IRON_SHOVEL;
            case "use_entity" -> Items.ARMOR_STAND; case "use_jukebox" -> Items.JUKEBOX;
            case "vehicle" -> Items.MINECART; case "wither_destroy", "wither_enter", "wither_spawn" -> Items.WITHER_SKELETON_SKULL;
            default -> Items.BARRIER;
        };
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics,mouseX,mouseY,partialTick);
        graphics.fill(left, 9, left + 3, 25, 0xffbe9de3);
        String heading = parent != null && parent.delegated() ? parent.adminLabel() + " · " + title.getString() : title.getString();
        heading = font.plainSubstrByWidth(heading, right-left-64);
        graphics.drawString(font, heading, left+9, 13, 0xfff0e7ff);
        String target = "公共权限";
        if (snapshot.target() != null) {
            var info = minecraft.getConnection() == null ? null : minecraft.getConnection().getPlayerInfo(snapshot.target());
            target = "玩家：" + (info == null ? snapshot.target() : info.getProfile().getName());
        }
        target = font.plainSubstrByWidth(target, Math.max(16,right-left-18-font.width(heading)));
        graphics.drawString(font, target, right - font.width(target), 13, 0xffded0ea);
        int top = listTop();
        if (visibleRows.isEmpty()) {
            graphics.drawCenteredString(font, "没有匹配的权限", width / 2, top + 6, 0xffcfc6dc);
        }
        for (int i=0;i<visibleRows.size();i++) {
            var entry=visibleRows.get(i); int y=top+i*ROW_HEIGHT;
            boolean hovered = mouseX >= left && mouseX < right - 93 && mouseY >= y && mouseY < y + 20;
            graphics.fill(left,y,right-93,y+20,hovered ? 0xdd433751 : 0xc026222e);
            graphics.fill(left,y,left+22,y+20,0xcc42364d);
            graphics.renderItem(new ItemStack(icon(entry.permission())),left+3,y+2);
            graphics.drawString(font,font.plainSubstrByWidth(description(entry).getString(),right-left-125),left+27,y+6,0xffffff);
        }
        graphics.drawString(font,font.plainSubstrByWidth((page+1) + " / " + pageCount + "   " + message,right-left-176),left,height-19,0xd8cedf);
        for(int i=0;i<visibleRows.size();i++) {
            int y=top+i*ROW_HEIGHT;
            if(mouseX>=left && mouseX<right-93 && mouseY>=y && mouseY<y+20 && font.width(description(visibleRows.get(i))) > right-left-125) {
                graphics.renderTooltip(font,description(visibleRows.get(i)),mouseX,mouseY); break;
            }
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
