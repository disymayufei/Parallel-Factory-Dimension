package cn.disy920.dimparallel_factory.client;

import cn.disy920.dimparallel_factory.factory.FactoryChunkPins;
import cn.disy920.dimparallel_factory.factory.vein.FactoryVein;
import cn.disy920.dimparallel_factory.factory.vein.FactoryVeinMap;

import net.neoforged.neoforge.network.registration.NetworkRegistry;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RecipesUpdatedEvent;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = "dimparallel_factory", value = Dist.CLIENT)
public final class FactoryVeinScreen extends Screen {
    private final FactoryConsoleScreen parent;
    private final String dimension, factoryName;
    private final Optional<UUID> subject;
    private Map<Integer, FactoryVein> sites = Map.of();
    private Map<Integer, Long> resetWaits=Map.of();
    private long veinRevision, waitsReceived;
    private boolean resetSupported;
    private FactoryVein kind;
    private int selected = -1, tile, left, top, side, right, ticks;
    private boolean ready, pending;
    private boolean showPins, pinPending;
    private boolean areaSupported;
    private int dragStart=-1, dragEnd=-1, dragButton=-1, lastClick=-1;
    private long lastClickTime;
    private FactoryChunkPins.State pinState;
    private String message = "";
    private MechanicalButton confirm;
    private final java.util.EnumMap<FactoryVein,MechanicalButton> choices = new java.util.EnumMap<>(FactoryVein.class);

    FactoryVeinScreen(FactoryConsoleScreen parent, String dimension, String factoryName, Optional<UUID> subject) {
        super(Component.literal("区块规划"));
        this.parent = parent;
        this.dimension = dimension;
        this.factoryName = factoryName;
        this.subject = subject;
        showPins = NetworkRegistry.hasChannel(Minecraft.getInstance().getConnection(), FactoryChunkPins.Request.TYPE.id());
    }

    public static void receivePins(FactoryChunkPins.State state) {
        if (Minecraft.getInstance().screen instanceof FactoryVeinScreen screen && screen.dimension.equals(state.id())) {
            screen.pinState=state;
            screen.pinPending=false;
            if (screen.showPins && !state.message().isEmpty()) {
                screen.message=state.message();
            }
            screen.controls();
        }
    }

    @SubscribeEvent
    public static void onRecipesUpdated(RecipesUpdatedEvent event) {
        if (Minecraft.getInstance().screen instanceof FactoryVeinScreen screen && !screen.showPins) {
            screen.rebuildWidgets();
        }
    }

    private void pins(FactoryChunkPins.Action action) {
        PacketDistributor.sendToServer(new FactoryChunkPins.Request(dimension,subject,selected,action));
    }

    public static void receive(FactoryVeinMap.State state) {
        if (Minecraft.getInstance().screen instanceof FactoryVeinScreen screen && screen.dimension.equals(state.dimension())) {
            screen.sites = state.sites();
            screen.ready = state.allowed();
            screen.pending = false;
            if (!screen.showPins && !state.message().isEmpty()) {
                screen.message = state.message();
            }
            screen.controls();
        }
    }

    public static void receiveReset(FactoryVeinMap.ResetState state) {
        if (Minecraft.getInstance().screen instanceof FactoryVeinScreen screen && screen.dimension.equals(state.map().dimension())) {
            screen.veinRevision=state.revision();
            screen.resetWaits=state.waits();
            screen.waitsReceived=net.minecraft.Util.getMillis();
            receive(state.map());
        }
    }

    private long waitMillis() {
        return Math.max(0,resetWaits.getOrDefault(selected,0L)-(net.minecraft.Util.getMillis()-waitsReceived));
    }

    private String resetLabel() {
        long minutes=(waitMillis()+59999)/60000;
        if (minutes>0) {
            return "剩余 "+minutes/1440+"天 "+minutes%1440/60+"时 "+minutes%60+"分";
        }
        return (resetWaits.containsKey(selected)?"重置":"核对并重置")+" · 返还 "+sites.get(selected).cost+" 点";
    }

    private void request(Optional<FactoryVein> placement) {
        PacketDistributor.sendToServer(new FactoryVeinMap.Request(dimension,subject,selected,placement));
    }

    private MechanicalButton button(int x,int y,int w,int h,String name,Runnable action) {
        return addRenderableWidget(new MechanicalButton(Button.builder(Component.literal(name), b -> action.run()).bounds(x,y,w,h)));
    }

    @Override
    protected void init() {
        dragStart=dragEnd=dragButton=lastClick=-1;
        areaSupported=NetworkRegistry.hasChannel(minecraft.getConnection(),FactoryChunkPins.Area.TYPE.id());
        resetSupported=NetworkRegistry.hasChannel(minecraft.getConnection(),FactoryVeinMap.Reset.TYPE.id());
        tile = Math.clamp(Math.min((width-144)/16,(height-60)/16), 4, 16);
        int size = tile*16, panel = Math.min(width-12,size+174);
        left=(width-panel)/2; right=left+panel; side=left+size+9;
        int spacing=Math.min(20,Math.max(14,(height-85)/7));
        top=Math.max(26,(height-Math.max(size,8*spacing))/2);
        int half=(right-side-2)/2;
        choices.clear();
        boolean both=NetworkRegistry.hasChannel(minecraft.getConnection(),FactoryChunkPins.Request.TYPE.id())
            && NetworkRegistry.hasChannel(minecraft.getConnection(),FactoryVeinMap.Request.TYPE.id());
        if (both) {
            button(right-76,top-23,76,19,showPins?"矿脉规划":"强加载设置",()->{
                showPins=!showPins; message=""; rebuildWidgets();
            });
        }
        if (showPins) {
            confirm=button(side,top+59,right-side,20,"设置强加载",()->{
                pinPending=true; controls();
                pins(pinState.pins().contains(selected)?FactoryChunkPins.Action.REMOVE:FactoryChunkPins.Action.ADD);
            });
            if (!pinPending) {
                pins(FactoryChunkPins.Action.READ);
            }
        } else {
            var recipes = minecraft.getConnection().getRecipeManager();
            var kinds = FactoryVein.values();
            java.util.Arrays.sort(kinds, java.util.Comparator.comparingInt(v -> v.cost));
            for (var v : kinds) {
                if (!v.availableIn(recipes)) {
                    continue;
                }
                int i=choices.size();
                choices.put(v,button(side+(i%2)*(half+2),top+16+(i/2)*spacing,half,spacing-1,v.label+" "+v.cost,()->{
                    kind=v; message=""; controls();
                }));
            }
            if (kind == null || !choices.containsKey(kind)) {
                kind = choices.keySet().stream().findFirst().orElse(null);
            }
            int rows = (choices.size()+1)/2;
            confirm=button(side,top+18+Math.max(1,rows)*spacing,right-side,18,"确认选址",()->{
                pending=true; controls();
                if (sites.containsKey(selected) && resetSupported) {
                    PacketDistributor.sendToServer(new FactoryVeinMap.Reset(dimension,subject,selected,veinRevision));
                } else {
                    request(Optional.of(kind));
                }
            });
            if (!ready && !pending) {
                request(Optional.empty());
            }
        }
        button(right-44,height-23,44,18,"返回",this::onClose);
        controls();
    }

    private void controls() {
        if (showPins) {
            boolean pinned=pinState!=null && pinState.pins().contains(selected);
            confirm.setMessage(Component.literal(pinned?"取消强加载":"设置强加载"));
            confirm.active=pinState!=null && pinState.allowed() && !pinPending && selected>=0
                && (pinned || pinState.pins().size()<pinState.cap());
            return;
        }
        int points=FactoryVein.remaining(sites);
        choices.forEach((v,b)->{ b.selected(v==kind); b.active=ready && !pending && points>=v.cost; });
        boolean occupied=sites.containsKey(selected);
        confirm.setMessage(Component.literal(occupied && resetSupported ? resetLabel() : "确认选址"));
        confirm.active=ready && !pending && selected>=0 && (occupied ? resetSupported && waitMillis()==0 : kind!=null && points>=kind.cost);
    }

    private int hovered(double mx,double my) {
        if (mx<left || my<top || mx>=left+tile*16 || my>=top+tile*16) {
            return -1;
        }
        return (int)(my-top)/tile*16+(int)(mx-left)/tile;
    }

    @Override
    public boolean mouseClicked(double mx,double my,int btn) {
        int cell=hovered(mx,my);
        if (showPins && cell>=0 && (btn==0 || btn==1 && areaSupported)) {
            selected=cell;
            message="";
            setFocused(null);
            if (!pinPending && pinState!=null && pinState.allowed()) {
                dragStart=dragEnd=cell;
                dragButton=btn;
            }
            controls();
            return true;
        }
        lastClick=-1;
        if (btn==0 && cell>=0) { selected=cell; message=""; setFocused(null); controls(); return true; }
        return super.mouseClicked(mx,my,btn);
    }

    private int boundedCell(double mx,double my) {
        return hovered(Math.clamp(mx,left,left+tile*16-1), Math.clamp(my,top,top+tile*16-1));
    }

    @Override
    public boolean mouseDragged(double mx,double my,int btn,double dx,double dy) {
        if (dragStart<0 || btn!=dragButton) {
            return super.mouseDragged(mx,my,btn,dx,dy);
        }
        dragEnd=boundedCell(mx,my);
        if (dragEnd!=dragStart) {
            lastClick=-1;
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mx,double my,int btn) {
        if (dragStart<0 || btn!=dragButton) {
            return super.mouseReleased(mx,my,btn);
        }
        int first=dragStart, end=boundedCell(mx,my);
        dragStart=dragEnd=dragButton=-1;
        if (first!=end && areaSupported) {
            lastClick=-1;
            pinPending=true;
            var action=btn==0 ? FactoryChunkPins.Action.ADD : FactoryChunkPins.Action.REMOVE;
            var request=new FactoryChunkPins.Request(dimension,subject,first,action);
            PacketDistributor.sendToServer(new FactoryChunkPins.Area(request,end));
        } else if (btn==0 && hovered(mx,my)==first) {
            long now=net.minecraft.Util.getMillis();
            if (first==lastClick && now-lastClickTime<=250) {
                lastClick=-1;
                if (confirm.active) {
                    confirm.onPress();
                }
            } else {
                lastClick=first; lastClickTime=now;
            }
        } else {
            lastClick=-1;
        }
        controls();
        return true;
    }

    @Override
    public boolean keyPressed(int key,int scan,int mods) {
        if (getFocused()==null) {
            int cell=selected<0?119:selected;
            int x=cell%16, z=cell/16;
            switch(key) {
                case GLFW.GLFW_KEY_UP -> z--;
                case GLFW.GLFW_KEY_DOWN -> z++;
                case GLFW.GLFW_KEY_LEFT -> x--;
                case GLFW.GLFW_KEY_RIGHT -> x++;
                default -> { return super.keyPressed(key,scan,mods); }
            }
            selected=Math.clamp(z,0,15)*16+Math.clamp(x,0,15); message=""; controls(); return true;
        }
        return super.keyPressed(key,scan,mods);
    }

    @Override
    public void render(GuiGraphics g,int mx,int my,float pt) {
        g.fill(left-4,top-23,right+4,height-2,0xff262c2b);
        g.fillGradient(left-4,top-23,right+4,top-3,0xffab8658,0xff7c6041);
        g.drawString(font,font.plainSubstrByWidth((showPins?"强加载设置":"矿脉规划")+" · "+factoryName,right-left-85),left+3,top-17,0xffffedc6);
        if (showPins) {
            g.drawString(font,pinState==null?"等待服务器":"已设置  "+pinState.pins().size()+" / "+pinState.cap(),side,top+3,0xffefd296);
            if (pinState!=null) {
                g.drawString(font,pinState.stage().label,side,top+20,0xfff4e7cc);
                String hint=pinState.cap()==0?"停机中，禁止新增":pinState.pins().size()>pinState.cap()?"已保留超额区块":"金色格为强加载区块";
                g.drawString(font,font.plainSubstrByWidth(hint,right-side),side,top+38,0xffcfba94);
            }
            if (top+103<height-23) {
                g.drawString(font,"双击切换单格",side,top+85,0xffe3d7bc);
                if (areaSupported) {
                    g.drawString(font,"左拖添加 · 右拖取消",side,top+98,0xffe3d7bc);
                }
            }
        } else {
            g.drawString(font,ready?"剩余点数  "+FactoryVein.remaining(sites)+" / 10":"等待服务器",side,top+3,0xffefd296);
            if (ready && choices.isEmpty()) {
                g.drawString(font,"服务器暂无可选矿脉",side,top+18,0xffcfba94);
            }
        }
        int hover=hovered(mx,my);
        var player=minecraft.player;
        int pos=player!=null && player.level().dimension().location().toString().equals(dimension)
            ? FactoryVein.cell(player.chunkPosition().x,player.chunkPosition().z) : -1;
        for (int i=0;i<256;i++) {
            int x=left+(i%16)*tile, y=top+(i/16)*tile;
            var v=sites.get(i);
            int color=(i%16+i/16)%2==0?0xff52634d:0xff495a46;
            if (showPins && pinState!=null && pinState.pins().contains(i)) {
                color=0xffce9945;
            }
            if (!showPins && v!=null) {
                color=v.color;
            }
            g.fill(x,y,x+tile-1,y+tile-1,color);
            if (i==pos) {
                g.fill(x+tile/2-1,y+tile/2-1,x+tile/2+2,y+tile/2+2,0xffffffff);
            }
            if (i==selected || i==hover) {
                g.renderOutline(x,y,tile,tile,i==selected?0xffffcd63:0xffe6e4cf);
            }
        }
        boolean box=showPins && areaSupported && dragStart>=0 && dragEnd!=dragStart;
        String info=message;
        if (box) {
            int x=left+Math.min(dragStart%16,dragEnd%16)*tile, z=top+Math.min(dragStart/16,dragEnd/16)*tile;
            int w=1+Math.abs(dragStart%16-dragEnd%16), h=1+Math.abs(dragStart/16-dragEnd/16);
            g.fill(x,z,x+w*tile,z+h*tile,dragButton==0?0x6658be8c:0x66dc6555);
            g.renderOutline(x,z,w*tile,h*tile,dragButton==0?0xff96e0b6:0xffff9d87);
            info=(dragButton==0?"松开添加":"松开取消")+" · "+w+" × "+h+" 区块";
        }
        if (info.isEmpty()) {
            info=selected<0?(showPins?"选择要设置的区块":"选择区块和矿种"):describe(selected);
        }
        g.drawString(font,font.plainSubstrByWidth(info,right-left-50),left,height-17,0xffefdcb6);
        super.render(g,mx,my,pt);
        if (hover>=0 && !box) {
            g.renderTooltip(font,Component.literal(describe(hover)+(hover==pos?" · 你在这里":"")),mx,my);
        }
    }

    private String describe(int cell) {
        var v=sites.get(cell);
        String status=showPins?(pinState!=null && pinState.pins().contains(cell)?"已强加载":"未设置"):(v==null?"空地":v.label);
        return "区块 ("+FactoryVein.x(cell)+", "+FactoryVein.z(cell)+") · "+status;
    }

    @Override
    public void tick() {
        if (!parent.verifyViewer()) {
            return;
        }
        ++ticks;
        if (showPins && !pinPending && ticks%20==0) {
            pins(FactoryChunkPins.Action.READ);
        }
        if (!showPins && !pending && ticks%100==0) {
            request(Optional.empty());
        }
        if (!showPins && ticks%20==0 && sites.containsKey(selected)) {
            controls();
        }
    }

    @Override
    public void onClose() { minecraft.setScreen(parent); }

    @Override
    public void renderBackground(GuiGraphics g,int x,int y,float pt) {}

    @Override
    public boolean isPauseScreen() { return false; }
}
