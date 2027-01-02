package cn.disy920.dimparallel_factory.client;

import cn.disy920.dimparallel_factory.factory.performance.FactoryLoadReport;
import cn.disy920.dimparallel_factory.factory.performance.FactoryLoadReport.Cell;
import cn.disy920.dimparallel_factory.factory.performance.FactoryLoadReport.Hotspot;
import cn.disy920.dimparallel_factory.factory.performance.DimensionTimings.Kind;
import java.util.List;
import cn.disy920.dimparallel_factory.factory.vein.FactoryVein;
import java.util.Locale;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

public final class FactoryLoadScreen extends Screen {
    private static final int GOLD = 0xffffd78b, PAPER = 0xfff4ebd8, MUTED = 0xffb9c5bc;
    private static final int[] SCALE = {0xff497e68,0xff76ad73,0xffb5be61,0xffe1b64e,0xffe98547,0xffd95040};
    private static int sequence;
    private static final Kind[] KINDS = Kind.values();
    private static final String[] LABELS = {"生物","机器","区块","物理模拟","锁等待","其他"};
    private static final int[] COLORS = {0xff93c680,0xffe4b46a,0xff6cb6df,0xffc394df,0xffe67c68,0xffa8b1aa};
    private Kind layer;
    private final Screen parent;
    private final String dimension;
    final boolean admin;
    private int left, right, top, side, tile, footer, ticket, rowHeight;
    private int selected = -1;
    private long peak, sentAt, copiedUntil;
    private boolean pending, started;
    private FactoryLoadReport report;
    private MechanicalButton refresh;
    private String error = "";

    FactoryLoadScreen(Screen parent, String dimension, String name, boolean admin) {
        super(Component.literal("负载分析 · " + name));
        this.parent = parent;
        this.dimension = dimension;
        this.admin = admin;
    }

    static boolean supported() {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && NetworkRegistry.hasChannel(connection,FactoryLoadReport.Request.TYPE.id())
            && NetworkRegistry.hasChannel(connection,FactoryLoadReport.TYPE.id());
    }

    @Override
    protected void init() {
        tile = Math.clamp(Math.min((width-184)/16,(height-110)/16),5,15);
        int size = 16*tile;
        int panel = Math.min(width-24,size+208);
        left = (width-panel)/2;
        right = left+panel;
        top = (height-Math.max(size,128))/2+5;
        side = left+size+10;
        footer = top+Math.max(size,128)+21;
        rowHeight = Math.min(34,(footer-top-51)/4);
        addRenderableWidget(new MechanicalButton(Button.builder(Component.literal("返回"), b -> onClose())
            .bounds(right-44,top-49,44,18)));
        for (int i=0; i<4; i++) {
            Kind category = i == 0 ? null : FactoryLoadReport.MAPPED.get(i-1);
            String label = category == null ? "耗时分布" : LABELS[category.ordinal()]+"热力图";
            int x = left+i*(right-left+3)/4;
            int w = left+(i+1)*(right-left+3)/4-x-3;
            addRenderableWidget(new MechanicalButton(Button.builder(Component.literal(label), b -> select(category))
                .bounds(x,top-24,w,18)).selected(layer==category));
        }
        refresh = addRenderableWidget(new MechanicalButton(Button.builder(Component.literal("重新采样"), b -> request())
            .bounds(right-70,footer,70,18)));
        if (!started) {
            request();
        }
        refresh.active = !pending;
    }

    private void select(Kind kind) {
        layer = kind;
        selected = -1;
        copiedUntil = 0;
        updatePeak();
        rebuildWidgets();
    }

    private void updatePeak() {
        if (report != null && layer != null) {
            peak = report.maps().get(layer).cells().values().stream().mapToLong(Cell::nanos).max().orElse(0);
        }
    }

    private void request() {
        started = pending = true;
        copiedUntil = 0;
        error = "";
        sentAt = Util.getMillis();
        refresh.active = false;
        ticket = ++sequence;
        PacketDistributor.sendToServer(new FactoryLoadReport.Request(ticket,dimension));
    }

    public static void receive(FactoryLoadReport result) {
        if (!(Minecraft.getInstance().screen instanceof FactoryLoadScreen s) || s.ticket != result.ticket() || !s.pending) {
            return;
        }
        s.pending = false;
        s.refresh.active = true;
        s.error = result.message();
        if (result.ticks() > 0) {
            s.report = result;
            s.updatePeak();
        }
    }

    @Override
    public void tick() {
        if (pending && Util.getMillis()-sentAt > 60000) {
            pending = false;
            refresh.active = true;
            error = "等待超时，请重试";
        }
    }

    private Cell cell(int index) {
        if (report == null || layer == null) {
            return FactoryLoadReport.EMPTY;
        }
        var map = report.maps().get(layer);
        return index < 0 ? map.total() : map.cells().getOrDefault(index,FactoryLoadReport.EMPTY);
    }

    private int hovered(double x, double y) {
        if (layer == null || x < left || y < top || x >= left+tile*16 || y >= top+tile*16) {
            return -1;
        }
        return ((int)y-top)/tile*16 + ((int)x-left)/tile;
    }

    private int rowAt(double x, double y) {
        if (x < side || x >= right || y < top+47) {
            return -1;
        }
        int row = ((int)y-top-47)/rowHeight;
        return row < cell(selected).top().size() ? row : -1;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        Kind kind = categoryAt(x,y);
        if (button == 0 && kind != null && FactoryLoadReport.MAPPED.contains(kind)) {
            select(kind);
            return true;
        }
        int index = hovered(x,y);
        if (index >= 0 && report != null && (button == 0 || button == 1)) {
            selected = button == 1 || index == selected ? -1 : index;
            copiedUntil = 0;
            return true;
        }
        int row = rowAt(x,y);
        if (button == 0 && row >= 0) {
            var pos = BlockPos.of(cell(selected).top().get(row).position());
            minecraft.keyboardHandler.setClipboard(coordinates(pos));
            copiedUntil = Util.getMillis()+1800;
            return true;
        }
        return super.mouseClicked(x,y,button);
    }

    private String time(long nanos) {
        double ms = nanos / (report.ticks()*1e6);
        return ms > 0 && ms < .001 ? "<0.001" : String.format(Locale.ROOT,"%.3f",ms);
    }

    private String coordinates(BlockPos pos) {
        return pos.getX()+" "+(layer == Kind.CHUNK ? "" : pos.getY()+" ")+pos.getZ();
    }

    private String name(Hotspot m) {
        if (layer == Kind.CHUNK) {
            var p = BlockPos.of(m.position());
            return chunk(FactoryVein.cell(p.getX() >> 4,p.getZ() >> 4));
        }
        var key = ResourceLocation.tryParse(m.type());
        if (layer == Kind.MOB && key != null) {
            return BuiltInRegistries.ENTITY_TYPE.getOptional(key).map(t -> t.getDescription().getString()).orElse(m.type());
        }
        return key == null ? m.type() : BuiltInRegistries.BLOCK.getOptional(key)
            .map(block -> block.getName().getString()).orElse(m.type());
    }

    private int color(long nanos) {
        if (peak == 0 || nanos == 0) {
            return admin ? 0xff45394c : 0xff374542;
        }
        return SCALE[(int)Math.round(Math.sqrt((double)nanos/peak)*(SCALE.length-1))];
    }

    private static String chunk(int i) {
        return "区块 " + FactoryVein.x(i) + ", " + FactoryVein.z(i);
    }

    private void drawGrid(GuiGraphics g, int hover) {
        int size = 16*tile;
        int here = -1;
        if (minecraft.player != null && minecraft.player.level().dimension().location().toString().equals(dimension)) {
            var pos = minecraft.player.chunkPosition();
            here = FactoryVein.cell(pos.x,pos.z);
        }
        g.fill(left-2,top-2,left+size+1,top+size+1,0xff131918);
        for (int i=0;i<256;i++) {
            int x=left+i%16*tile, y=top+i/16*tile;
            g.fill(x,y,x+tile-1,y+tile-1,color(cell(i).nanos()));
            if (here == i) {
                g.fill(x+tile/2-2,y+tile/2-2,x+tile/2+2,y+tile/2+2,0xff202220);
                g.fill(x+tile/2-1,y+tile/2-1,x+tile/2+1,y+tile/2+1,0xffffffff);
            }
            if (selected == i || hover == i) {
                g.renderOutline(x-1,y-1,tile+1,tile+1,selected==i ? GOLD : 0xffffffff);
            }
        }
        int y = top+size+5;
        g.drawString(font,"低",left,y,MUTED);
        int w = (size-28)/SCALE.length;
        for (int i=0;i<SCALE.length;i++) {
            g.fill(left+13+i*w,y+1,left+12+(i+1)*w,y+7,SCALE[i]);
        }
        g.drawString(font,"高",left+size-10,y,MUTED);
    }

    private void drawDetails(GuiGraphics g, int row) {
        if (report == null) {
            g.drawString(font,pending ? "正在采样…" : "暂无采样",side,top+4,GOLD);
            g.drawString(font,"分析维度内的六项耗时",side,top+22,MUTED);
            g.drawString(font,"跳过降频期间的空闲刻",side,top+36,MUTED);
            return;
        }
        var scope = cell(selected);
        String duration = time(scope.nanos())+" ms/tick";
        String scopeName = layer == Kind.CHUNK ? "逐区块更新" : "全厂"+LABELS[layer.ordinal()];
        g.drawString(font,selected<0 ? scopeName : chunk(selected),side,top,GOLD);
        g.drawString(font,duration,right-font.width(duration),top,PAPER);
        double share = report.levelNanos() == 0 ? 0 : (double)scope.nanos()/report.levelNanos();
        g.fill(side,top+14,right,top+18,0xff161d1c);
        g.fill(side,top+14,side+(int)((right-side)*Math.min(1,share)),top+18,admin?0xffce92d7:0xffd5ad66);
        String ratio = String.format(Locale.ROOT,"占维度 %.1f%%",share*100);
        g.drawString(font,ratio,side,top+22,MUTED);
        String count = scope.count()+switch (layer) {
            case MOB -> " 个生物";
            case CHUNK -> " 个区块";
            default -> " 个位置";
        };
        g.drawString(font,count,right-font.width(count),top+22,MUTED);
        g.drawString(font,"耗时排行",side,top+35,GOLD);
        String copy = "点击复制坐标";
        g.drawString(font,copy,right-font.width(copy),top+35,MUTED);
        if (scope.top().isEmpty()) {
            g.drawString(font,"未采到该类更新",side,top+55,MUTED);
            if (layer == Kind.CHUNK) {
                g.drawString(font,"区块管理开销不分摊到地图",side,top+70,MUTED);
            }
        }
        for (int i=0;i<scope.top().size();i++) {
            var m = scope.top().get(i);
            int y=top+47+i*rowHeight;
            g.fill(side,y,right,y+rowHeight-1,row==i ? 0xff65533d : admin ? 0xff493751 : 0xff36413e);
            String value=time(m.nanos())+" ms";
            int end=right-4-font.width(value);
            g.drawString(font,font.plainSubstrByWidth(name(m),end-side-10),side+4,y+2,PAPER);
            g.drawString(font,value,end,y+2,GOLD);
            g.drawString(font,(layer == Kind.CHUNK ? "中心 X/Z " : "")+coordinates(BlockPos.of(m.position())),side+4,y+rowHeight-11,MUTED);
        }
    }

    private int barHeight() { return (footer-top-21)/KINDS.length; }

    private Kind categoryAt(double x, double y) {
        if (layer != null || report == null || x < left || x >= right || y < top+15) {
            return null;
        }
        int i = ((int)y-top-15)/barHeight();
        return i < KINDS.length ? KINDS[i] : null;
    }

    private void drawOverview(GuiGraphics g, Kind hovered) {
        if (report == null) {
            g.drawCenteredString(font,pending ? "正在采集维度耗时…" : "暂无数据",width/2,top+46,GOLD);
            g.drawCenteredString(font,"只统计实际执行模拟的 tick",width/2,top+65,MUTED);
            return;
        }
        int x = left;
        long sum = 0;
        for (Kind k : KINDS) {
            sum += report.cost(k);
            int end = left+(int)Math.round((right-left)*sum/(double)Math.max(1,report.levelNanos()));
            g.fill(x,top,end,top+9,COLORS[k.ordinal()]);
            x = end;
        }
        for (Kind k : KINDS) {
            int i = k.ordinal(), y = top+15+i*barHeight(), mid = y+barHeight()/2;
            double share = report.cost(k)/(double)Math.max(1,report.levelNanos());
            g.fill(left,y,right,y+barHeight()-2,k==hovered ? 0xff584f40 : admin ? 0xff493751 : 0xff323d39);
            g.fill(left,y,left+3,y+barHeight()-2,COLORS[i]);
            String label = LABELS[i]+(FactoryLoadReport.MAPPED.contains(k) ? " ›" : "");
            g.drawString(font,label,left+8,mid-5,PAPER);
            int start = left+58, end = right-134;
            g.fill(start,mid-4,end,mid+2,0xff19201f);
            g.fill(start,mid-4,start+(int)Math.round((end-start)*share),mid+2,COLORS[i]);
            String pct = String.format(Locale.ROOT,"%.1f%%",share*100);
            g.drawString(font,pct,right-89-font.width(pct),mid-5,COLORS[i]);
            String ms = time(report.cost(k))+" ms/tick";
            g.drawString(font,ms,right-5-font.width(ms),mid-5,PAPER);
        }
    }

    private static String description(Kind kind) {
        return switch (kind) {
            case MOB -> "生物更新及检查，按首次采到的位置归类";
            case MACHINE -> "方块实体更新，含模组机器";
            case CHUNK -> "区块系统总耗时，地图仅显示逐区块更新";
            case PHYSICS -> "Sable 物理子步与前后处理，含原生内部等待";
            case LOCK -> "仅统计进入 Sable 维度更新共享锁的等待";
            case OTHER -> "其余耗时，含计划刻、非生物实体和未分类等待";
        };
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        int hover = hovered(mx,my), row = rowAt(mx,my);
        Kind category = categoryAt(mx,my);
        g.fill(0,0,width,height,0x66000000);
        g.fill(left-9,top-54,right+9,footer+24,admin?FactoryAdminStyle.FRAME:0xff141816);
        g.fill(left-7,top-52,right+7,footer+22,admin?FactoryAdminStyle.BODY:0xff282f2d);
        g.fillGradient(left-7,top-52,right+7,top-28,admin?FactoryAdminStyle.HEADER_TOP:0xffd8b573,
            admin?FactoryAdminStyle.HEADER_BOTTOM:0xffa37b48);
        g.drawString(font,font.plainSubstrByWidth(title.getString(),right-left-52),left+2,top-44,
            admin?FactoryAdminStyle.TEXT:0xff2c271e,false);
        if (layer == null) {
            drawOverview(g,category);
        } else {
            drawGrid(g,hover);
            drawDetails(g,row);
        }
        g.hLine(left,right,footer-3,admin?FactoryAdminStyle.LIP:0xff826d4e);
        String status = "选择热力图查看具体位置";
        if (report != null) {
            status = "维度 "+time(report.levelNanos())+" ms/tick · "+report.ticks()+" 刻"
                +(report.truncated() ? " · 部分样本" : "");
            if (layer == Kind.CHUNK) {
                status = "区块系统 "+time(report.cost(layer))+" ms · 可定位 "+time(cell(-1).nanos())+" ms";
            }
        }
        if (copiedUntil > Util.getMillis()) {
            status = "已复制方块坐标";
        } else if (pending) {
            status = "采样中 · 等待 20 次实际模拟";
        } else if (!error.isEmpty()) {
            status = report == null ? error : "保留上次结果 · "+error;
        }
        g.drawString(font,font.plainSubstrByWidth(status,right-left-76),left,footer+5,error.isEmpty()?PAPER:0xffffaa86);
        super.render(g,mx,my,pt);
        if (category != null) {
            g.renderTooltip(font,Component.literal(description(category)),mx,my);
        } else if (hover >= 0 && report != null) {
            int x=FactoryVein.x(hover)*16, z=FactoryVein.z(hover)*16;
            g.renderComponentTooltip(font,List.of(
                Component.literal(chunk(hover)+" · "+time(cell(hover).nanos())+" ms/tick"),
                Component.literal("X "+x+"~"+(x+15)+" Z "+z+"~"+(z+15)),
                Component.literal("左键选中 · 右键回全厂")),mx,my);
        } else if (row >= 0) {
            var m = cell(selected).top().get(row);
            g.renderTooltip(font,Component.literal((layer == Kind.CHUNK ? "逐区块" : m.type()+" · ")+"更新 "+m.calls()+" 次"),mx,my);
        }
    }

    @Override
    public void onClose() { minecraft.setScreen(parent); }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void renderBackground(GuiGraphics g, int x, int y, float pt) {}
}
