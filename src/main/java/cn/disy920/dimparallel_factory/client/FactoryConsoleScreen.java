package cn.disy920.dimparallel_factory.client;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import cn.disy920.dimparallel_factory.DimParallelMod;
import cn.disy920.dimparallel_factory.factory.FactoryChunkPins;
import cn.disy920.dimparallel_factory.factory.FactoryRegistry;
import cn.disy920.dimparallel_factory.factory.console.AddPlayerFactory;
import cn.disy920.dimparallel_factory.factory.console.AdminReply;
import cn.disy920.dimparallel_factory.factory.console.AdminRequest;
import cn.disy920.dimparallel_factory.factory.console.ConsoleRequest;
import cn.disy920.dimparallel_factory.factory.console.ConsoleRequest.Action;
import cn.disy920.dimparallel_factory.factory.console.ConsoleSnapshot;
import cn.disy920.dimparallel_factory.factory.console.ConsoleSnapshot.Row;
import cn.disy920.dimparallel_factory.factory.console.FactoryDisplayName;
import cn.disy920.dimparallel_factory.factory.console.FactoryGroupSnapshot;
import cn.disy920.dimparallel_factory.factory.console.FactoryGuiSnapshot;
import cn.disy920.dimparallel_factory.factory.console.FactoryInbox;
import cn.disy920.dimparallel_factory.factory.console.FactoryInviteRequest;
import cn.disy920.dimparallel_factory.factory.performance.FactoryHeat;
import cn.disy920.dimparallel_factory.factory.performance.FactoryHeatSnapshot;
import cn.disy920.dimparallel_factory.factory.travel.SpacetimeGear;
import cn.disy920.dimparallel_factory.factory.vein.FactoryVeinMap;

import java.util.*;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

public final class FactoryConsoleScreen extends Screen {
    private enum Page { OVERVIEW, MANAGEMENT, NAMES, EDIT_NAME, ADMIN_FACTORY, ADMINS, INVITE, PERMISSION_SELECT, VEIN_FACTORY, PICK }
    private static final int INK = 0xff35372f, GOLD = 0xffd9b775;
    private ConsoleSnapshot data;
    private CreativeGearScreen directory;
    private @Nullable UUID subject;
    private String subjectName;
    private Map<String,FactoryHeatSnapshot.Entry> heat = Map.of();
    public static void receiveHeat(FactoryHeatSnapshot snapshot) {
        var screen=FactoryGuiClient.consoleParent(Minecraft.getInstance().screen);
        if (screen!=null && Objects.equals(screen.subject,snapshot.delegated().orElse(null)) && !screen.heat.equals(snapshot.entries())) {
            screen.heat=snapshot.entries();
            if (screen.page==Page.OVERVIEW) {
                screen.rebuildWidgets();
            }
        }
    }
    private Page page;
    private Page permissionOrigin;
    private String selected = "", expanded = "", nextExpanded = "", draft = "", feedback = "";
    private long animationStart;
    private double animationFrom, animationTo;
    private int left, right, top, bottom, scroll, maxScroll, ticks;
    private UUID person;
    private List<ConsoleSnapshot.Person> people = List.of();
    private int peoplePage, peoplePages;
    private boolean grant;
    private String managerFactory = "";
    private List<FactoryInbox.Invitation> invitations = List.of();
    private final Set<String> inviteDimensions = new LinkedHashSet<>();

    @FunctionalInterface private interface Painter { void draw(GuiGraphics g,int y); }
    private record Line(int height, boolean detail, Painter painter, List<AbstractWidget> widgets) {}
    private final List<Line> lines = new ArrayList<>();

    private FactoryConsoleScreen(ConsoleSnapshot snapshot) {
        super(Component.literal("工厂控制台"));
        data = snapshot;
        page = snapshot.mode() == ConsoleSnapshot.Mode.PICK ? Page.PICK : Page.OVERVIEW;
    }

    public static void receiveAdmin(AdminReply reply) {
        var mc = Minecraft.getInstance();
        if (!CreativeGearScreen.canView(mc)) {
            return;
        }
        if (reply.data() instanceof ConsoleSnapshot opening && opening.mode() == ConsoleSnapshot.Mode.OPEN) {
            if (!(mc.screen instanceof CreativeGearScreen directory) || !directory.awaiting(reply.subject())) {
                return;
            }
            var screen = new FactoryConsoleScreen(opening);
            screen.directory = directory;
            screen.subject = reply.subject();
            screen.subjectName = directory.selectedName();
            mc.setScreen(screen);
            return;
        }
        var current = FactoryGuiClient.consoleParent(mc.screen);
        if (current == null || !reply.subject().equals(current.subject)) {
            return;
        }
        switch (reply.data()) {
            case ConsoleSnapshot data -> receive(data, current.subject);
            case FactoryInbox inbox -> receiveInbox(inbox, current.subject);
            case FactoryGuiSnapshot data -> FactoryGuiClient.open(data);
            case FactoryGroupSnapshot data -> FactoryGroupScreen.open(data);
            default -> { }
        }
    }

    public static void receive(ConsoleSnapshot snapshot) { receive(snapshot, null); }

    private static void receive(ConsoleSnapshot snapshot, @Nullable UUID expected) {
        var mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        if (snapshot.mode() == ConsoleSnapshot.Mode.OPEN || snapshot.mode() == ConsoleSnapshot.Mode.PICK) {
            mc.setScreen(new FactoryConsoleScreen(snapshot));
        } else {
            var screen = mc.screen instanceof FactoryInvitationScreen popup ? popup.parent : FactoryGuiClient.consoleParent(mc.screen);
            if (screen == null || !Objects.equals(screen.subject, expected)) {
                return;
            }
            if (screen.page == Page.PICK) {
                screen.data = new ConsoleSnapshot(ConsoleSnapshot.Mode.PICK, screen.data.token(), snapshot.destination(),
                    snapshot.rows(), List.of(), 0, 0, snapshot.message());
            } else {
                screen.data = snapshot;
            }
            if (!snapshot.message().isEmpty()) {
                screen.feedback = snapshot.message();
            }
            if (snapshot.mode() == ConsoleSnapshot.Mode.PLAYERS && (screen.page == Page.ADMINS || screen.page == Page.INVITE)
                    && screen.managerFactory.equals(snapshot.token())) {
                screen.people = snapshot.people(); screen.peoplePage = snapshot.peoplePage(); screen.peoplePages = snapshot.peoplePages();
            }
            screen.rebuildWidgets();
        }
    }

    public static void receiveInbox(FactoryInbox inbox) { receiveInbox(inbox, null); }

    private static void receiveInbox(FactoryInbox inbox, @Nullable UUID expected) {
        var current = Minecraft.getInstance().screen;
        var console = current instanceof FactoryInvitationScreen popup ? popup.parent : FactoryGuiClient.consoleParent(current);
        if (console == null || !Objects.equals(console.subject, expected)) {
            return;
        }
        console.invitations = inbox.invitations();
        console.rebuildWidgets();
        if (current instanceof FactoryInvitationScreen popup) {
            popup.update(inbox.invitations(), console.feedback);
        }
    }

    private void selectPlayer(Page next) {
        person = null;
        inviteDimensions.clear();
        people = List.of();
        peoplePages = 0;
        go(next);
        if (next == Page.INVITE) {
            managerFactory = "";
        }
        act(Action.PLAYERS, managerFactory, "0");
    }

    public static void request(Action action,String id,String value) {
        PacketDistributor.sendToServer(new ConsoleRequest(action,id,value));
    }

    private void act(Action action, String id, String value) {
        if (subject == null) {
            request(action, id, value);
        } else {
            PacketDistributor.sendToServer(new AdminRequest(subject, new AdminRequest.Console(new ConsoleRequest(action,id,value))));
        }
    }

    boolean delegated() { return subject != null; }

    String adminLabel() { return "代管 · " + subjectName; }

    String headerName() { return delegated() ? adminLabel() : viewerName(); }

    UUID subjectId() { return subject == null ? minecraft.player.getUUID() : subject; }

    private String viewerName() { return subject == null ? minecraft.player.getGameProfile().getName() : subjectName; }

    void invite(FactoryInviteRequest invite) {
        if (subject == null) {
            PacketDistributor.sendToServer(invite);
        } else {
            PacketDistributor.sendToServer(new AdminRequest(subject, new AdminRequest.Invite(invite)));
        }
    }

    static void command(@Nullable FactoryConsoleScreen parent, String command) {
        if (parent == null || parent.subject == null) {
            Minecraft.getInstance().player.connection.sendCommand(command);
        } else {
            PacketDistributor.sendToServer(new AdminRequest(parent.subject, new AdminRequest.Permissions(command)));
        }
    }

    boolean verifyViewer() {
        if (subject == null || CreativeGearScreen.canView(minecraft)) {
            return true;
        }
        minecraft.setScreen(null);
        return false;
    }

    private void go(Page next) {
        page = next; scroll = 0; feedback = ""; rebuildWidgets();
    }

    private @Nullable Row row(String id) { return data.rows().stream().filter(r -> r.id().equals(id)).findFirst().orElse(null); }

    private boolean canAppoint(Row row) {
        return mine(row) || (PublicFactory.ID.equals(row.id()) && subject == null && row.manage()
            && minecraft.player != null && minecraft.player.hasPermissions(2));
    }

    private boolean mine(Row r) { return r.owner().equals(subjectId()); }

    private static String load(Row r) {
        if (r.closing()) {
            return "卸载中";
        }
        if (!r.loaded()) {
            return "未加载";
        }
        return r.ms()<0 ? "采样中" : String.format(Locale.ROOT,"%.2f",r.ms());
    }

    private MechanicalButton button(int x,int y,int w,String label,Runnable fn) {
        return addRenderableWidget(new MechanicalButton(Button.builder(Component.literal(label),b -> fn.run()).bounds(x,y,w,20)));
    }

    private void line(int height, boolean detail, Painter paint, AbstractWidget... widgets) {
        lines.add(new Line(height,detail,paint,List.of(widgets)));
    }

    private MechanicalButton choice(String label,Runnable fn) {
        var button = button(left,top,right-left,label,fn);
        line(24,false,null,button);
        return button;
    }

    private void textLine(String label) {
        line(17,false,(g,y)->g.drawString(font,font.plainSubstrByWidth(label,right-left-4),left+2,y+4,0xffe1dbc8));
    }

    @Override
    protected void init() {
        lines.clear();
        left = Math.max(10,(width-430)/2); right=width-left; top=62; bottom=height-30;
        if (!invitations.isEmpty()) {
            int nameWidth = font.width(headerName());
            int nameLeft = right - 3 - nameWidth;
            int badgeRight = nameLeft - 14;
            addRenderableWidget(FactoryInvitationScreen.indicator(badgeRight - 18, 6,
                () -> minecraft.setScreen(new FactoryInvitationScreen(this, invitations))));
        }
        if (page != Page.PICK) {
            int w=(right-left-6)/3;
            button(left,33,w,"概况",()->go(Page.OVERVIEW)).selected(page == Page.OVERVIEW).active = page != Page.OVERVIEW;
            button(left+w+3,33,w,"管理",()->go(Page.MANAGEMENT)).selected(page != Page.OVERVIEW && page != Page.PERMISSION_SELECT).active = page != Page.MANAGEMENT;
            button(left+2*w+6,33,right-(left+2*w+6),"权限",this::permissions).selected(page == Page.PERMISSION_SELECT);
        } else {
            top=38;
        }
        button(right-52,height-25,52,page==Page.OVERVIEW || page==Page.PICK || page==Page.MANAGEMENT ? (directory==null?"关闭":"返回"):"返回",this::onClose);
        switch (page) {
            case OVERVIEW -> overview();
            case MANAGEMENT -> {
                if (delegated() && net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(
                        minecraft.getConnection(), AddPlayerFactory.TYPE.id())) {
                    int count = (int)data.rows().stream().filter(this::mine).count();
                    int max = FactoryRegistry.MAX_FACTORIES;
                    var add = choice("添加工厂维度（" + count + "/" + max + "）",
                        () -> PacketDistributor.sendToServer(new AddPlayerFactory(subject, count)));
                    add.active = count < max;
                }
                choice("设置管理员",()->{
                    var own = data.rows().stream().filter(this::canAppoint).toList();
                    if (own.size() > 1) {
                        go(Page.ADMIN_FACTORY);
                    } else { managerFactory = ""; selectPlayer(Page.ADMINS); }
                });
                choice("维度命名",()->go(Page.NAMES));
                boolean hasPins = net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(minecraft.getConnection(), FactoryChunkPins.Request.TYPE.id());
                if (hasPins || net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(minecraft.getConnection(), FactoryVeinMap.Request.TYPE.id())) {
                    choice(hasPins ? "区块规划" : "矿脉规划", () -> {
                        var available = data.rows().stream().filter(r -> r.manage() && !PublicFactory.ID.equals(r.id())).toList();
                        if (available.size() == 1) {
                            openVeins(available.getFirst());
                        } else {
                            go(Page.VEIN_FACTORY);
                        }
                    });
                }
                if (net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(minecraft.getConnection(), FactoryInviteRequest.TYPE.id())) {
                    choice("邀请其他玩家",()->selectPlayer(Page.INVITE));
                }
            }
            case NAMES, PERMISSION_SELECT, PICK -> {
                textLine(page==Page.PICK ? "选择本次传送地" : page==Page.NAMES ? "选择要命名的工厂" : "选择权限管理对象");
                int count=0;
                for (var r:data.rows()) {
                    if ((page == Page.NAMES && PublicFactory.ID.equals(r.id())) || (page==Page.PICK ? !r.travel() : !r.manage())) {
                        continue;
                    }
                    count++;
                    choice(r.label(),()->{
                        if (page==Page.PICK) {
                            act(Action.TRAVEL,r.id(),data.token());
                            minecraft.setScreen(null);
                        } else if (page==Page.PERMISSION_SELECT) {
                            openPermissions(r);
                        } else { selected=r.id(); draft=FactoryDisplayName.suffixOrDefault(r.suffix()); go(Page.EDIT_NAME); }
                    });
                }
                if (count==0) {
                    textLine("暂无可选的工厂维度");
                }
            }
            case EDIT_NAME -> rename();
            case VEIN_FACTORY -> {
                textLine("选择要规划区块的工厂");
                for (var r : data.rows()) if (r.manage() && !PublicFactory.ID.equals(r.id())) {
                    choice(r.label(), () -> openVeins(r));
                }
            }
            case ADMIN_FACTORY -> {
                textLine("选择要设置管理员的工厂");
                for (var r : data.rows()) if (canAppoint(r)) {
                    choice(r.label(), () -> {
                        managerFactory = r.id();
                        selectPlayer(Page.ADMINS);
                    });
                }
            }
            case ADMINS, INVITE -> playerManagement();
        }
        layout();
    }

    private void permissions() {
        var allowed=data.rows().stream().filter(Row::manage).toList();
        var from = page==Page.EDIT_NAME ? row(selected) : page==Page.OVERVIEW ? row(expanded) : null;
        if (from!=null && from.manage()) {
            openPermissions(from);
        } else if (allowed.size()==1) {
            openPermissions(allowed.getFirst());
        } else if(page!=Page.PERMISSION_SELECT){permissionOrigin=page;go(Page.PERMISSION_SELECT);}
    }

    private void openVeins(Row row) {
        minecraft.setScreen(new FactoryVeinScreen(this, row.id(), row.name(), Optional.ofNullable(subject)));
    }

    private void openPermissions(Row r) {
        command(this, "factory gui "+r.id()+" public");
    }

    private void rename() {
        var r=row(selected);
        if (r==null || !r.manage()) { textLine("没有该工厂的管理权限"); return; }
        textLine("维度命名 · "+r.label());
        String prefix=r.ownerName()+"的";
        int space=Math.min(font.width(prefix)+8,(right-left)/2);
        var nameBox=addRenderableWidget(new EditBox(font,left+space,top,right-left-space,20,Component.literal("维度名称后半段")));
        nameBox.setMaxLength(64); nameBox.setValue(draft); nameBox.setResponder(v->draft=v);
        nameBox.setHint(Component.literal("留空恢复默认名称"));
        line(25,false,(g,y)->g.drawString(font,font.plainSubstrByWidth(prefix,space-2),left,y+6,GOLD),nameBox);
        choice("保存名称",()->{
            draft = FactoryDisplayName.stripOwnerPrefix(r.ownerName(), draft);
            nameBox.setValue(draft);
            act(Action.RENAME,r.id(),draft);
        });
    }

    private void playerManagement() {
        var own=managerFactory.isEmpty() ? data.rows().stream().filter(this::mine).findFirst().orElse(null) : row(managerFactory);
        if (page==Page.ADMINS && own==null) {textLine("你还没有自己的工厂");return;}
        if (person!=null) {
            var target=people.stream().filter(p->p.id().equals(person)).findFirst().orElse(null);
            if(target==null){person=null;playerManagement();return;}
            if (page == Page.INVITE) { invitationForm(target); return; }
            textLine("设置管理员 · "+target.name());
            choice((grant?"[✓] ":"[ ] ")+own.label(),()->{grant=!grant;rebuildWidgets();}).selected(grant);
            choice("保存授权",()->{
                act(grant?Action.GRANT:Action.REVOKE,own.id(),person.toString());
                act(Action.PLAYERS,managerFactory,Integer.toString(peoplePage));
            });
            return;
        }
        textLine("选择在线或离线玩家");
        for(var p:people) choice((p.online()?"[在线] ":"[离线] ")+p.name()+(page==Page.ADMINS && p.manager()?" · 管理员":""),()->{
            person=p.id(); grant=p.manager(); inviteDimensions.clear(); feedback=""; scroll=0;rebuildWidgets();
        });
        if(people.isEmpty()) {
            textLine(peoplePages==0?"正在读取玩家名单":"暂无其他已知玩家");
        }
        if(peoplePage>0) {
            choice("上一页",()->act(Action.PLAYERS,managerFactory,Integer.toString(peoplePage-1)));
        }
        if(peoplePage+1<peoplePages) {
            choice("下一页",()->act(Action.PLAYERS,managerFactory,Integer.toString(peoplePage+1)));
        }
    }

    private void invitationForm(ConsoleSnapshot.Person target) {
        textLine("邀请 " + target.name() + " 加入工厂");
        var eligible = data.rows().stream().filter(r -> r.manage() && !PublicFactory.ID.equals(r.id()) && !r.owner().equals(target.id())).toList();
        inviteDimensions.removeIf(id -> eligible.stream().noneMatch(row -> row.id().equals(id)));
        for (var r : eligible) {
            choice((inviteDimensions.contains(r.id()) ? "[✓] " : "[ ] ") + r.label(), () -> {
                if (!inviteDimensions.remove(r.id())) {
                    inviteDimensions.add(r.id());
                }
                feedback = "";
                rebuildWidgets();
            }).selected(inviteDimensions.contains(r.id()));
        }
        if (eligible.isEmpty()) { textLine("没有可邀请该玩家加入的工厂"); return; }
        var send = button(left, top, right-left, "发送邀请", () -> {
            invite(new FactoryInviteRequest(FactoryInviteRequest.Action.SEND, target.id(), List.copyOf(inviteDimensions)));
        });
        send.active = !inviteDimensions.isEmpty() && inviteDimensions.size() <= FactoryInviteRequest.MAX_BATCH;
        line(24, false, null, send);
        if (inviteDimensions.size() > FactoryInviteRequest.MAX_BATCH) {
            textLine("请分批发送邀请");
        }
    }

    private void overview() {
        UUID owner=null;
        for (var r:data.rows()) {
            if (!r.owner().equals(owner)) {owner=r.owner();textLine(PublicFactory.ID.equals(r.id()) ? PublicFactory.NAME : mine(r) && subject==null?"我拥有的工厂":r.ownerName()+"的工厂");}
            boolean active=r.id().equals(expanded);
            var status=heat.get(r.id());
            String load=status!=null ? status.stage().label : active ? "" : "负载："+load(r);
            var header=new MechanicalButton(Button.builder(Component.literal(r.label()),b->toggle(r.id())).bounds(left,top,right-left,20)) {
                @Override
                protected void drawContents(GuiGraphics g,int textColor,boolean highlighted) {
                    int x=getX(), y=getY();
                    g.drawString(font,(r.id().equals(expanded)?"▼ ":"▶ ")+font.plainSubstrByWidth(r.label(),Math.max(8,getWidth()-font.width(load)-36)),x+10,y+6,textColor);
                    g.drawString(font,load,x+getWidth()-10-font.width(load),y+6,textColor);
                }
            }.selected(active);
            line(23,false,null,addRenderableWidget(header));
            if(active) {
                detail(r);
            }
        }
        if(data.rows().isEmpty()) {
            textLine("暂无可访问的工厂");
        }
    }

    private void detail(Row r) {
        // 在默认的 854×480 游戏窗口中，两个操作按钮都要完整可见。
        int previewHeight = Math.clamp(bottom - top - 113, 29, 54);
        int imageHeight = previewHeight - 4;
        int imageWidth = imageHeight * 480 / 290;
        int labelX = left + imageWidth + 8;
        boolean analyze = r.manage() && FactoryLoadScreen.supported();
        int labelWidth = Math.max(8,right-labelX-(analyze ? 72 : 4));
        var analysis = analyze ? button(right-66,top,64,"负载分析",
            () -> minecraft.setScreen(new FactoryLoadScreen(this,r.id(),r.name(),delegated()))) : null;
        if (analysis != null) {
            analysis.active = r.loaded() && !r.closing();
        }
        line(previewHeight,true,(g,y)->{
            g.fill(left,y,right,y+previewHeight-2,delegated()?0xff48364e:0xff243d34);
            g.blit(FactoryMetrics.WORKSHOP,left+4,y+1,imageWidth,imageHeight,0,0,480,290,480,290);
            g.drawString(font,font.plainSubstrByWidth(r.name(),labelWidth),labelX,y+previewHeight/2-11,GOLD);
            g.drawString(font,font.plainSubstrByWidth("256 × 256 · "+(r.closing()?"卸载中":r.loaded()?"已加载":"未加载"),labelWidth),labelX,y+previewHeight/2+2,0xffd3d8c9);
        }, analysis == null ? new AbstractWidget[0] : new AbstractWidget[]{analysis});
        line(18,true,(g,y)->FactoryMetrics.reading(g,font,left,right,y,"forced",Component.translatable("gui.dimparallel_factory.creative.chunks",r.forced())));
        line(18,true,(g,y)->FactoryMetrics.reading(g,font,left,right,y,"duration",Component.literal(load(r)+(r.loaded()&&r.ms()>=0?" ms/tick":""))));
        line(13,true,(g,y)->FactoryMetrics.pressure(g,font,left,right,y,r.ms()));
        var status=heat.get(r.id());
        if (status!=null) {
            line(18,true,(g,y)->g.drawString(font,status.detail(),left+5,y+4,0xffffbb75));
            if (r.manage() && status.stage()==FactoryHeat.Stage.LOCKED) {
                var retry=button(left,top,right-left,"申请试运行",()->act(Action.HEAT_TRIAL,r.id(),""));
                retry.active=r.loaded() && !r.closing();
                line(24,true,null,retry);
            }
        }
        boolean chosen=data.destination().equals(r.id()) && r.travel();
        int w=(right-left-4)/2;
        var dest=button(left,top,w,chosen?"当前传送地 · 取消":r.travel()?"设为传送地":"无传送权限",
            ()->act(chosen?Action.CLEAR:Action.DESTINATION,r.id(),""));
        dest.selected(chosen);
        dest.active=r.travel() && !r.closing();
        var unload=button(left+w+4,top,right-left-w-4,r.closing()?"正在卸载":r.players()>0?"有玩家，无法卸载":"卸载",()->act(Action.UNLOAD,r.id(),""));
        unload.active=r.manage() && r.loaded() && !r.closing() && r.players()==0;
        line(24,true,null,dest,unload);
    }

    private double fraction() {
        double t=Math.clamp((Util.getMillis()-animationStart)/220d,0d,1d);
        return animationTo+(animationFrom-animationTo)*Math.pow(1-t,3);
    }

    private void animate(double from,double to){animationFrom=from;animationTo=to;animationStart=Util.getMillis();}

    private void toggle(String id) {
        if (expanded.isEmpty()) {expanded=id;animate(0,1);}
        else if(expanded.equals(id) && animationTo==0){nextExpanded="";animate(fraction(),1);}
        else {nextExpanded=expanded.equals(id)?"":id;animate(fraction(),0);}
        rebuildWidgets();
    }

    private void layout() {
        double fraction=fraction();
        int heightUsed=0;
        for(var l:lines)heightUsed+=l.detail()?(int)Math.round(l.height()*fraction):l.height();
        maxScroll=Math.max(0,heightUsed-(bottom-top));scroll=Math.clamp(scroll,0,maxScroll);
        int y=top-scroll;
        for(var l:lines){
            for(var w:l.widgets()){
                w.setY(y); w.visible=(!l.detail()||fraction>.99) && y>=top && y+w.getHeight()<=bottom;
            }
            y+=l.detail()?(int)Math.round(l.height()*fraction):l.height();
        }
    }

    @Override
    public void render(GuiGraphics g,int mx,int my,float partial){
        if(page==Page.OVERVIEW && !expanded.isEmpty() && animationTo==0 && Util.getMillis()-animationStart>=220){
            expanded = nextExpanded;
            nextExpanded = "";
            if (!expanded.isEmpty()) {
                animate(0,1);
            }
            rebuildWidgets();
        }
        layout();
        if (delegated()) {
            FactoryAdminStyle.panel(g, left, right, height);
        } else {
            g.fill(left-7,2,right+7,height-2,0xff171b17);
            g.fill(left-5,4,right+5,height-4,0xff303630);
            g.fillGradient(left-5,4,right+5,28,0xffdbbc7f,0xffa38250);
            g.hLine(left-5,right+4,28,0xff71583b);
            g.hLine(left-5,right+4,height-29,0xff595f50);
        }
        var mainHand = minecraft.player.getMainHandItem();
        var gear = mainHand.getItem() instanceof SpacetimeGear ? mainHand : minecraft.player.getOffhandItem();
        g.renderItem(gear.getItem() instanceof SpacetimeGear ? gear : DimParallelMod.SPACETIME_GEAR.toStack(),left,7);
        g.drawString(font,page==Page.PICK?"选择传送地":"工厂控制台",left+22,12,delegated()?FactoryAdminStyle.TEXT:INK,false);
        String viewer=headerName();
        g.drawString(font,viewer,right-3-font.width(viewer),12,delegated()?FactoryAdminStyle.TEXT:INK,false);
        // Screen.render 在绘制控件前会绘制原版模糊背景。此处通过 renderBackground 提供自己的背景。
        int y=top-scroll;
        double factor=fraction();
        for (var l:lines) {
            int h=l.detail()?(int)Math.round(l.height()*factor):l.height();
            if(l.painter()!=null && h>0 && y<bottom && y+h>top){
                g.enableScissor(left,Math.max(top,y),right,Math.min(bottom,y+h));
                l.painter().draw(g,y);
                g.disableScissor();
            }
            y+=h;
        }
        super.render(g,mx,my,partial);
        String hint=feedback.isEmpty() && maxScroll>0?"滚轮浏览":feedback;
        g.drawString(font,font.plainSubstrByWidth(hint,right-left-60),left,height-19,0xffeee4c9);
        if (maxScroll>0) {
            int viewport=bottom-top;
            int thumb=Math.max(6,viewport*viewport/(viewport+maxScroll));
            int thumbTop=top+(viewport-thumb)*scroll/maxScroll;
            g.fill(right+1,top,right+3,bottom,0xff1f2420);
            g.fill(right+1,thumbTop,right+3,thumbTop+thumb,GOLD);
        }
    }

    @Override
    public void renderBackground(GuiGraphics g,int x,int y,float pt) {}

    @Override
    public boolean mouseScrolled(double x,double y,double h,double v) {
        scroll=Math.clamp(scroll-(int)Math.signum(v)*28,0,maxScroll);layout();return v!=0;
    }

    @Override
    public void tick() {
        if(verifyViewer() && page==Page.OVERVIEW && ++ticks%40==0) {
            act(Action.REFRESH,"","");
        }
    }

    @Override
    public void onClose() {
        switch(page) {
            case EDIT_NAME -> go(Page.NAMES);
            case ADMINS, INVITE -> {
                if (person != null) {
                    person = null;
                    scroll = 0;
                    feedback = "";
                    rebuildWidgets();
                } else {
                    go(page==Page.ADMINS && !managerFactory.isEmpty() ? Page.ADMIN_FACTORY : Page.MANAGEMENT);
                }
            }
            case ADMIN_FACTORY -> go(Page.MANAGEMENT);
            case NAMES, VEIN_FACTORY -> go(Page.MANAGEMENT);
            case PERMISSION_SELECT -> go(permissionOrigin==null?Page.OVERVIEW:permissionOrigin);
            default -> {
                if (directory != null) {
                    minecraft.setScreen(directory);
                } else {
                    super.onClose();
                }
            }
        }
    }

    @Override
    public boolean isPauseScreen(){return false;}
}
