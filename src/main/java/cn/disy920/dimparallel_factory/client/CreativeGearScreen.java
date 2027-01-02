package cn.disy920.dimparallel_factory.client;

import cn.disy920.dimparallel_factory.DimParallelMod;
import cn.disy920.dimparallel_factory.factory.console.AdminRequest;
import cn.disy920.dimparallel_factory.factory.console.ConsoleRequest;
import cn.disy920.dimparallel_factory.factory.console.CreativeConsoleSnapshot;
import cn.disy920.dimparallel_factory.factory.console.FactoryChunkCount;
import cn.disy920.dimparallel_factory.factory.console.FactoryPlayerSearch;
import cn.disy920.dimparallel_factory.factory.console.FactoryPlayerSearch.Person;
import cn.disy920.dimparallel_factory.factory.console.LoadedFactorySnapshot;
import cn.disy920.dimparallel_factory.factory.console.LoadedFactorySnapshot.Entry;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.client.gui.components.EditBox;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.jetbrains.annotations.Nullable;

public final class CreativeGearScreen extends Screen {
    private enum Tab { OVERVIEW, PLAYERS }
    private enum Sort { NAME, TIME, PLAYERS }
    private static final int ROW = 18;
    private Tab tab = Tab.OVERVIEW;
    private CreativeConsoleSnapshot data;
    private List<PlayerInfo> players = List.of();
    private int left, right, top, bottom, rows, page, ticks;
    private MechanicalButton previous, next;
    private boolean supportsDirectory;
    private EditBox search;
    private String query = "";
    private List<Person> matches = List.of();
    private List<Person> online = List.of();
    private final List<MechanicalButton> peopleButtons = new ArrayList<>();
    private Person pending;
    private int searchDelay;
    private boolean searching;

    boolean awaiting(UUID id) { return tab == Tab.PLAYERS && pending != null && id.equals(pending.id()); }

    String selectedName() { return pending.name(); }

    public static void receiveSearch(FactoryPlayerSearch reply) {
        if (Minecraft.getInstance().screen instanceof CreativeGearScreen screen && screen.tab == Tab.PLAYERS && screen.query.equals(reply.query())) {
            screen.searching = false;
            screen.matches = reply.matches();
            screen.turn(0);
        }
    }
    private Sort sort = Sort.NAME;
    private List<Entry> factories = List.of();
    private int firstFactory, factoryRows;
    private static final int DETAIL_LINES = 4;
    private final List<FactoryHeader> headers = new ArrayList<>();
    private String expanded = "";
    private int expandedIndex = -1, forcedChunks = -1;
    private long animationStart;
    private double revealFrom;
    private boolean collapsing;
    private boolean supportsFactoryList, supportsDetails;
    private MechanicalButton unload;
    private MechanicalButton analysis;
    private MechanicalButton earlierFactories, laterFactories;

    private static Component label(String key) { return Component.translatable("gui.dimparallel_factory.creative." + key); }

    private CreativeGearScreen(CreativeConsoleSnapshot data) {
        super(label("title"));
        this.data = data;
    }

    public static void receive(CreativeConsoleSnapshot data) {
        var mc = Minecraft.getInstance();
        if (!canView(mc)) {
            return;
        }
        if (data.open() && mc.screen == null) {
            mc.setScreen(new CreativeGearScreen(data));
        } else if (mc.screen instanceof CreativeGearScreen screen) {
            screen.data = data;
        }
    }

    public static void receiveLoaded(LoadedFactorySnapshot snapshot) {
        if (Minecraft.getInstance().screen instanceof CreativeGearScreen screen) {
            screen.factories = snapshot.entries();
            screen.sortFactories();
            screen.scrollFactories(0);
        }
    }

    public static void receiveDetail(FactoryChunkCount detail) {
        if (Minecraft.getInstance().screen instanceof CreativeGearScreen screen && screen.expanded.equals(detail.dimension())) {
            screen.forcedChunks = detail.forced();
        }
    }

    private void sortFactories() {
        var language = minecraft.getLanguageManager().getSelected().replace('_', '-');
        Collator collator = Collator.getInstance(Locale.forLanguageTag(language));
        Comparator<Entry> byName = Comparator.comparing(Entry::name, collator).thenComparing(Entry::dimension);
        Comparator<Entry> order = switch (sort) {
            case NAME -> byName;
            case TIME -> Comparator.comparingDouble(Entry::msPerTick).reversed().thenComparing(byName);
            case PLAYERS -> Comparator.comparingInt(Entry::players).reversed().thenComparing(byName);
        };
        int previous = expandedIndex;
        factories = factories.stream().sorted(order).toList();
        expandedIndex = -1;
        for (int i = 0; !expanded.isEmpty() && i < factories.size(); i++) {
            if (expanded.equals(factories.get(i).dimension())) { expandedIndex = i; break; }
        }
        if (expandedIndex < 0) {
            clearDetail();
        } else if (previous >= 0 && firstFactory >= previous && firstFactory <= previous+DETAIL_LINES) {
            firstFactory += expandedIndex-previous;
        }
    }

    static boolean canView(Minecraft mc) {
        return mc.player != null && mc.player.isCreative() && mc.player.hasPermissions(2)
            && mc.player.getMainHandItem().is(DimParallelMod.CREATIVE_SPACETIME_GEAR.get());
    }

    private MechanicalButton button(int x, int y, int w, Component text, Runnable press) {
        return addRenderableWidget(new MechanicalButton(Button.builder(text, b -> press.run()).bounds(x, y, w, 20)));
    }

    private void switchTab(Tab destination) {
        pending = null;
        tab = destination;
        page = 0;
        rebuildWidgets();
        if (tab == Tab.OVERVIEW) {
            refresh();
        }
    }

    @Override
    protected void init() {
        left = Math.max(10, (width - 370) / 2);
        right = width - left;
        supportsDirectory = NetworkRegistry.hasChannel(minecraft.getConnection(), AdminRequest.TYPE.id());
        pending = null;
        peopleButtons.clear();
        rows = Math.clamp((height - (supportsDirectory ? 140 : 108)) / ROW, 1, 6);
        supportsFactoryList = NetworkRegistry.hasChannel(minecraft.getConnection(), LoadedFactorySnapshot.TYPE.id());
        supportsDetails = NetworkRegistry.hasChannel(minecraft.getConnection(), FactoryChunkCount.TYPE.id());
        headers.clear();
        analysis = null;
        factoryRows = Math.clamp((height - 144) / ROW, 1, 5);
        int panelHeight = tab == Tab.OVERVIEW && supportsFactoryList ? 138 + factoryRows * ROW : (tab == Tab.PLAYERS && supportsDirectory ? 123 : 91) + rows * ROW;
        top = Math.max(3, (height - panelHeight) / 2);
        bottom = top + panelHeight;
        int half = (right - left - 4) / 2;
        button(left, top+29, half, label("overview"), () -> switchTab(Tab.OVERVIEW))
            .selected(tab == Tab.OVERVIEW).active = tab != Tab.OVERVIEW;
        button(left+half+4, top+29, right-left-half-4, label("players"), () -> switchTab(Tab.PLAYERS))
            .selected(tab == Tab.PLAYERS).active = tab != Tab.PLAYERS;
        button(right-52, bottom-24, 52, CommonComponents.GUI_DONE, this::onClose);
        if (tab == Tab.PLAYERS) {
            if (supportsDirectory) {
                search = addRenderableWidget(new EditBox(font, left+2, top+54, right-left-4, 19, label("find_player")));
                search.setHint(label("find_player"));
                search.setMaxLength(64);
                search.setValue(query);
                search.setResponder(this::changeQuery);
                for (int i = 0; i < rows; i++) {
                    final int slot = i;
                    var item = new MechanicalButton(Button.builder(Component.empty(), b -> choose(slot))
                            .bounds(left+2, top+89+i*ROW, right-left-4, ROW-1)) {
                        @Override
                        protected void drawContents(GuiGraphics g, int color, boolean highlighted) {
                            var person = personAt(slot);
                            if (person == null) {
                                return;
                            }
                            var info = minecraft.getConnection().getPlayerInfo(person.id());
                            var skin = info == null ? net.minecraft.client.resources.DefaultPlayerSkin.get(person.id()) : info.getSkin();
                            PlayerFaceRenderer.draw(g, skin, getX()+9, getY()+2, 13);
                            var state = label(person.online() ? "player_online" : "player_offline");
                            int end = getX()+getWidth()-10-font.width(state);
                            g.drawString(font, font.plainSubstrByWidth(person.name(),end-getX()-30), getX()+27,getY()+4,color);
                            g.drawString(font,state,end,getY()+4,person.online()?0xffb5d298:0xffc5bcb3);
                        }
                    };
                    peopleButtons.add(addRenderableWidget(item));
                }
                if (!query.isEmpty()) {
                    changeQuery(query);
                }
            }
            previous = button(left, bottom-24, 54, Component.translatable("spectatorMenu.previous_page"), () -> turn(-1));
            next = button(left+58, bottom-24, 54, Component.translatable("spectatorMenu.next_page"), () -> turn(1));
        } else if (supportsFactoryList) {
            int start = left + 42;
            int width = (right - start - 8) / 3;
            sortButton(start, width, Sort.NAME, "name");
            sortButton(start+width+3, width, Sort.TIME, "time");
            sortButton(start+2*(width+3), right-2-(start+2*(width+3)), Sort.PLAYERS, "players");
            earlierFactories = button(left, bottom-24, 54, Component.translatable("spectatorMenu.previous_page"), () -> scrollFactories(-factoryRows));
            laterFactories = button(left+58, bottom-24, 54, Component.translatable("spectatorMenu.next_page"), () -> scrollFactories(factoryRows));
            int offset = FactoryLoadScreen.supported() ? (right-left)/2 : 0;
            if (offset > 0) {
                analysis = button(left,top,offset-3,Component.literal("负载分析"),() -> {
                    if (expandedIndex >= 0) {
                        var entry = factories.get(expandedIndex);
                        minecraft.setScreen(new FactoryLoadScreen(this,entry.dimension(),entry.name(),true));
                    }
                });
                analysis.setHeight(ROW);
            }
            unload = button(left+offset, top, right-left-offset, label("unload"), () -> {
                if (expandedIndex >= 0 && factories.get(expandedIndex).players() == 0) {
                    FactoryConsoleScreen.request(ConsoleRequest.Action.CREATIVE_UNLOAD, expanded, "");
                }
            });
            unload.setHeight(ROW);
            for (int i = 0; i < factoryRows; i++) headers.add(addRenderableWidget(new FactoryHeader()));
            scrollFactories(0);
        }
        updatePlayers();
    }

    private void sortButton(int x, int width, Sort mode, String key) {
        button(x, top+54, width, label(key), () -> {
            sort = mode;
            sortFactories();
            firstFactory = expandedIndex >= 0 ? expandedIndex : 0;
            rebuildWidgets();
        }).selected(sort == mode).active = sort != mode;
    }

    private int lineCount() { return factories.size() + (expandedIndex >= 0 ? DETAIL_LINES : 0); }

    private int entryAt(int line) {
        if (expandedIndex < 0 || line <= expandedIndex) {
            return line;
        }
        return line > expandedIndex + DETAIL_LINES ? line - DETAIL_LINES : expandedIndex;
    }

    private void clearDetail() {
        expanded = "";
        expandedIndex = -1;
        forcedChunks = -1;
        collapsing = false;
    }

    private void toggle(Entry entry) {
        if (entry.dimension().equals(expanded)) {
            revealFrom = reveal();
            collapsing = !collapsing;
        } else {
            expanded = entry.dimension();
            expandedIndex = factories.indexOf(entry);
            firstFactory = expandedIndex;
            forcedChunks = -1;
            collapsing = false;
            revealFrom = 0;
            refresh();
        }
        animationStart = Util.getMillis();
        scrollFactories(0);
    }

    private double reveal() {
        double t = Math.clamp((Util.getMillis()-animationStart)/180d, 0d, 1d);
        double target = collapsing ? 0 : 1;
        return target + (revealFrom-target)*Math.pow(1-t, 3);
    }

    private void scrollFactories(int delta) {
        int limit = Math.max(0, lineCount() - factoryRows);
        firstFactory = Math.clamp(firstFactory + delta, 0, limit);
        if (tab == Tab.OVERVIEW && earlierFactories != null) {
            earlierFactories.visible = laterFactories.visible = limit > 0;
            earlierFactories.active = firstFactory > 0;
            laterFactories.active = firstFactory < limit;
            layoutFactories();
        }
    }

    private void changeQuery(String value) {
        query = value;
        pending = null;
        matches = List.of();
        page = 0;
        searching = !value.isBlank();
        searchDelay = searching ? 3 : 0;
        if (previous != null) {
            turn(0);
        }
    }

    private List<Person> visiblePeople() { return query.isBlank() ? online : matches; }

    private @Nullable Person personAt(int slot) {
        int i = page*rows+slot;
        var list = visiblePeople();
        return i >= list.size() ? null : list.get(i);
    }

    private void choose(int slot) {
        var person = personAt(slot);
        if (person == null) {
            return;
        }
        pending = person;
        PacketDistributor.sendToServer(new AdminRequest(person.id(),
            new AdminRequest.Console(new ConsoleRequest(ConsoleRequest.Action.OPEN, "", ""))));
    }

    private void updatePlayers() {
        var connection = minecraft.getConnection();
        if (connection == null) {
            return;
        }
        players = connection.getOnlinePlayers().stream()
            .sorted(Comparator.comparing(info -> info.getProfile().getName(), String.CASE_INSENSITIVE_ORDER)).toList();
        if (tab == Tab.PLAYERS) {
            online = players.stream().map(p -> new Person(p.getProfile().getId(), p.getProfile().getName(), true)).toList();
            turn(0);
        }
    }

    private int pages() { return Math.max(1, ((supportsDirectory ? visiblePeople().size() : players.size())+rows-1) / rows); }

    private void turn(int step) {
        page = Math.clamp(page+step, 0, pages()-1);
        for (int i = 0; i < peopleButtons.size(); i++) {
            var person = personAt(i);
            var button = peopleButtons.get(i);
            button.visible = person != null;
            if (person != null) {
                button.setMessage(Component.literal(person.name()));
            }
        }
        previous.visible = next.visible = pages() > 1;
        previous.active = page > 0;
        next.active = page+1 < pages();
    }

    private void refresh() { FactoryConsoleScreen.request(ConsoleRequest.Action.CREATIVE_REFRESH, expanded, ""); }

    @Override
    public void tick() {
        if (!canView(minecraft)) { onClose(); return; }
        if (tab == Tab.PLAYERS && searchDelay > 0 && --searchDelay == 0) {
            FactoryConsoleScreen.request(ConsoleRequest.Action.CREATIVE_FIND, "", query);
        }
        if (++ticks % 20 == 0) {
            updatePlayers();
        }
        if (tab == Tab.OVERVIEW && ticks % 40 == 0) {
            refresh();
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        g.fill(left-6, top-2, right+6, bottom+2, 0xff201d23);
        g.fill(left-4, top, right+4, bottom, FactoryAdminStyle.BODY);
        g.fillGradient(left-4, top, right+4, top+24, FactoryAdminStyle.HEADER_TOP, FactoryAdminStyle.HEADER_BOTTOM);
        g.renderItem(DimParallelMod.CREATIVE_SPACETIME_GEAR.toStack(), left+1, top+4);
        g.drawString(font, title, left+23, top+8, 0xffffeefb);
        if (tab == Tab.OVERVIEW && supportsFactoryList) {
            drawFactories(g, mx, my);
        } else if (tab == Tab.OVERVIEW) {
            reading(g, top+55, "factories", Integer.toString(data.factories()));
            reading(g, top+75, "slots", data.occupiedSlots() + " / " + data.slotLimit());
            reading(g, top+95, "online", Integer.toString(players.size()));
        } else if (supportsDirectory) {
            if (!query.isBlank()) {
                int visible = Math.clamp(matches.size()-page*rows, 0, rows);
                int end = top+90+visible*ROW;
                g.fill(left+1, top+74, right-1, end+1, FactoryAdminStyle.LIP);
                g.fill(left+2, top+75, right-2, end, 0xff302336);
            }
            var caption = query.isBlank() ? "online_list" : searching ? "searching" : matches.isEmpty() ? "no_match" : "suggestions";
            g.drawString(font, label(caption), left+5, top+78, 0xffe3c4da);
            if (pages() > 1) {
                g.drawString(font, (page+1)+" / "+pages(), left+119, bottom-18, 0xffd2cbbd);
            }
        } else {
            for (int i = page*rows; i < Math.min((page+1)*rows, players.size()); i++) {
                var player = players.get(i);
                int y = top+55 + (i%rows)*ROW;
                g.fill(left, y, right, y+ROW-1, 0xff424740);
                PlayerFaceRenderer.draw(g, player.getSkin(), left+4, y+2, 13);
                g.drawString(font, player.getProfile().getName(), left+23, y+4, 0xfff4ecd8);
            }
            if (players.isEmpty()) {
                g.drawString(font, label("no_players"), left+4, top+59, 0xffd2cbbd);
            }
            if (pages() > 1) {
                g.drawString(font, (page+1) + " / " + pages(), left+119, bottom-18, 0xffd2cbbd);
            }
        }
        super.render(g, mx, my, partial);
    }

    private void drawFactories(GuiGraphics g, int mx, int my) {
        g.fill(left, top+52, right, top+76, 0xff292e2c);
        g.drawString(font, label("sort"), left+6, top+60, 0xffe8dfc9);
        int timeRight = right - 50, countRight = right - 7;
        g.drawString(font, label("loaded"), left+5, top+81, 0xffebcbe4);
        var timeHeading = label("time_unit");
        g.drawString(font, timeHeading, timeRight-font.width(timeHeading), top+81, 0xffdbd3c5);
        var playerHeading = label("players");
        g.drawString(font, playerHeading, countRight-font.width(playerHeading), top+81, 0xffdbd3c5);
        int yStart = top+94;
        if (collapsing && reveal() == 0) {
            firstFactory = entryAt(firstFactory);
            clearDetail();
            scrollFactories(0);
        }
        layoutFactories();
        if (expandedIndex >= 0) {
            drawDetail(g, yStart);
        }
        if (factories.isEmpty()) {
            g.drawString(font, label("no_loaded"), left+5, yStart+5, 0xffc6c4ba);
        }
        var summary = Component.translatable("gui.dimparallel_factory.creative.summary", data.factories(), data.occupiedSlots(), data.slotLimit(), players.size());
        g.drawString(font, summary, left+4, bottom-39, 0xffd2cbbd);
        if (lineCount() > factoryRows) {
            int end = entryAt(firstFactory+factoryRows-1)+1;
            g.drawString(font, (entryAt(firstFactory)+1) + "–" + end + " / " + factories.size(), left+120, bottom-18, 0xffd2cbbd);
            int track = factoryRows * ROW, thumb = Math.max(5, track * factoryRows / lineCount());
            int thumbTop = yStart + (track-thumb) * firstFactory / (lineCount()-factoryRows);
            g.fill(right+1, yStart, right+3, yStart+track, 0xff252725);
            g.fill(right+1, thumbTop, right+3, thumbTop+thumb, 0xffbe9e79);
        }
    }

    private void drawDetail(GuiGraphics g, int start) {
        int y = start+(expandedIndex+1-firstFactory)*ROW;
        int clipTop = Math.max(start, y);
        int clipEnd = Math.min(start+factoryRows*ROW, y+(int)Math.round(DETAIL_LINES*ROW*reveal()));
        if (clipEnd <= clipTop) {
            return;
        }
        var entry = factories.get(expandedIndex);
        g.enableScissor(left, clipTop, right, clipEnd);
        int metricsLeft = left;
        if (right-left >= 275) {
            g.fill(left, y, left+55, y+35, 0xff243d34);
            g.blit(FactoryMetrics.WORKSHOP, left+1, y+1, 53, 32, 0, 0, 480, 290, 480, 290);
            metricsLeft += 56;
        }
        FactoryMetrics.reading(g, font, metricsLeft, right, y, "forced", forcedChunks < 0
            ? Component.literal("…") : Component.translatable("gui.dimparallel_factory.creative.chunks", forcedChunks));
        FactoryMetrics.reading(g, font, metricsLeft, right, y+ROW, "duration", entry.msPerTick() < 0
            ? label("sampling") : Component.literal(time(entry)+" ms/tick"));
        FactoryMetrics.pressure(g, font, left, right, y+2*ROW, entry.msPerTick());
        g.disableScissor();
    }

    private void layoutFactories() {
        int start = top+94;
        for (int slot = 0; slot < headers.size(); slot++) {
            int line = firstFactory + slot, index = entryAt(line);
            FactoryHeader header = headers.get(slot);
            header.visible = index < factories.size() && (index != expandedIndex || line == index);
            if (header.visible) {
                header.bind(factories.get(index), start+slot*ROW);
            }
        }
        if (unload == null) {
            return;
        }
        int y = start+(expandedIndex+DETAIL_LINES-firstFactory)*ROW;
        unload.visible = expandedIndex >= 0 && !collapsing && reveal() > .98 && y >= start && y+ROW <= start+factoryRows*ROW;
        if (analysis != null) {
            analysis.visible = unload.visible;
            analysis.setY(y);
        }
        if (expandedIndex >= 0) {
            boolean empty = factories.get(expandedIndex).players() == 0;
            if (unload.active != empty) {
                unload.setMessage(label(empty ? "unload" : "occupied"));
            }
            unload.active = empty;
            unload.setY(y);
        }
    }

    private static String time(Entry entry) {
        return entry.msPerTick() < 0 ? "—" : String.format(Locale.ROOT, "%.2f", entry.msPerTick());
    }

    private final class FactoryHeader extends MechanicalButton {
        private Entry entry;
        private FactoryHeader() {
            super(Button.builder(Component.empty(), b -> {
                FactoryHeader header = (FactoryHeader)b;
                if (header.entry != null) {
                    toggle(header.entry);
                }
            }).bounds(left, top, right-left, ROW-1));
        }

        private void bind(Entry value, int y) {
            if (!value.equals(entry)) {
                setMessage(Component.literal(value.name()));
            }
            entry = value;
            setY(y);
            active = supportsDetails;
            selected(expanded.equals(value.dimension()));
        }

        @Override
        protected void drawContents(GuiGraphics g, int color, boolean highlighted) {
            int timeRight = right-50, countRight = right-10, y = getY()+4;
            String arrow = supportsDetails ? (expanded.equals(entry.dimension()) ? "▼ " : "▶ ") : "";
            String name = font.plainSubstrByWidth(entry.name(), Math.max(12, timeRight-left-64-font.width(arrow)));
            g.drawString(font, arrow+name, left+10, y, color);
            String duration = time(entry), count = Integer.toString(entry.players());
            g.drawString(font, duration, timeRight-font.width(duration), y, 0xffe7b8de);
            g.drawString(font, count, countRight-font.width(count), y, color);
            if (highlighted && !name.equals(entry.name())) {
                setTooltipForNextRenderPass(getMessage());
            }
        }
    }

    private void reading(GuiGraphics g, int y, String key, String value) {
        g.fill(left, y, right, y+18, 0xff424740);
        g.drawString(font, label(key), left+6, y+5, 0xffe8dfc9);
        g.drawString(font, value, right-6-font.width(value), y+5, 0xffe7b8de);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (tab == Tab.PLAYERS && supportsDirectory && !query.isEmpty() && key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            search.setValue("");
            return true;
        }
        if (tab == Tab.PLAYERS && supportsDirectory && search != null && search.isFocused()) {
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER && personAt(0) != null) { choose(0); return true; }
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN && personAt(0) != null) { setFocused(peopleButtons.getFirst()); return true; }
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double h, double v) {
        if (tab == Tab.OVERVIEW && supportsFactoryList && v != 0 && lineCount() > factoryRows) {
            scrollFactories(v > 0 ? -1 : 1);
            return true;
        }
        if (tab != Tab.PLAYERS || v == 0 || pages() == 1) {
            return false;
        }
        turn(v > 0 ? -1 : 1);
        return true;
    }

    @Override
    public void renderBackground(GuiGraphics g, int x, int y, float partial) {}

    @Override
    public boolean isPauseScreen() { return false; }
}
