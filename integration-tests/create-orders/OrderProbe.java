package probe;

import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.content.logistics.BigItemStack;
import com.simibubi.create.content.logistics.factoryBoard.*;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlock.PanelSlot;
import com.simibubi.create.content.logistics.packagerLink.*;
import com.simibubi.create.content.logistics.stockTicker.*;
import com.simibubi.create.content.logistics.box.PackageItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.item.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.*;
import net.neoforged.fml.common.Mod;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

@Mod("orderprobe")
public class OrderProbe {
    final String mode = System.getProperty("probe.mode");
    final BlockPos pos = new BlockPos(5,86,-1);
    final UUID owner = new UUID(123, 456);
    final CountDownLatch overlap = new CountDownLatch(2);
    final CountDownLatch competing = new CountDownLatch(2);
    ServerLevel a,b,c;
    StockTickerBlockEntity ticker, second;
    volatile String error;
    String last;
    final List<String> messages=new ArrayList<>();
    UUID network;
    int pausedAt = -1;
    static final java.util.concurrent.CompletableFuture<Void> diskGate = new java.util.concurrent.CompletableFuture<>();
    public static volatile boolean diskPaused;
    public static boolean fallbackSeen;
    public static volatile boolean copperWasQueued;
    private int restoreCopperAt;
    public static java.util.concurrent.CompletableFuture<Void> slowFlush(java.util.concurrent.CompletableFuture<Void> original) {
        if (!"slow-flush".equals(System.getProperty("probe.mode")) && !GaugeIsolationProbe.pauseFlush()) { return original; }
        diskPaused = true;
        return original.thenCombine(diskGate, (a,b) -> null);
    }
    public static void slowLog(String state) {
        if ("slow-log".equals(System.getProperty("probe.mode")) && state.equals("packing")) {
            diskPaused = true;
            diskGate.join();
        }
    }

    FactoryPanelBehaviour gauge;
    ItemStack parcel;
    FakePlayer player;
    public static FakePlayer online;
    public static StockTickerBlockEntity stockView;
    private final TwoFactoryStockProbe twoFactoryStock = new TwoFactoryStockProbe();
    private final BlueIceRestockProbe iceRestock = new BlueIceRestockProbe();
    private final GaugeIsolationProbe gaugeIsolation = new GaugeIsolationProbe();
    private final RequesterPulseProbe requesterPulse = new RequesterPulseProbe();
    private final QueueRecoveryProbe recovery = new QueueRecoveryProbe();
    private final FxntGaugeProbe controllerGauge = new FxntGaugeProbe();

    public OrderProbe() {
        if (mode.startsWith("freight-")) {
            NeoForge.EVENT_BUS.addListener(new FreightReplayProbe()::tick);
        }
        NeoForge.EVENT_BUS.addListener(this::server);
        NeoForge.EVENT_BUS.addListener(this::world);
        NeoForge.EVENT_BUS.addListener(this::beforeWorld);
    }
    static void check(boolean result, String name) {
        if (!result) { throw new AssertionError(name); }
    }
    /** Add-ons may rebuild panel behaviours on first tick. Simulate the next player edit
     * against the current block and panel slot, not a Java reference from setblock. */
    static FactoryPanelBehaviour currentPanel(FactoryPanelBehaviour old) {
        var board = (FactoryPanelBlockEntity)old.getWorld().getBlockEntity(old.getPos());
        var panel = board.panels.get(old.slot);
        if (old != panel) {
            System.out.println("GAUGE_REBOUND " + old.getPos() + " slot=" + old.slot + " old=" + old.getClass().getName()
                + " now=" + panel.getClass().getName() + " boardChanged=" + (old.panelBE() != board));
            check(panel.active && old.network.equals(panel.network) && old.recipeAddress.equals(panel.recipeAddress)
                && ItemStack.isSameItemSameComponents(old.getFilter(), panel.getFilter()), "replacement changed panel setup");
        }
        return panel;
    }
    ServerLevel load(MinecraftServer s, int i) throws Exception {
        String id = FactoryRuntime.require(s).ensureOwned(new UUID(0, i));
        var l = FactoryRuntime.loader(s).load(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(id))).orElseThrow();
        l.setChunkForced(0,0,true);
        l.setChunkForced(0,-1,true);
        return l;
    }
    void handle(MinecraftServer s, ServerLevel level, String command) {
        s.getCommands().performPrefixedCommand(s.createCommandSourceStack().withLevel(level),command);
    }
    PackageOrderWithCrafts order(int n) {
        return PackageOrderWithCrafts.simple(List.of(new BigItemStack(new ItemStack(Items.IRON_INGOT),n)));
    }
    void playerOrder(int n) {
        new PackageOrderRequestPacket(pos, order(n), "delivery A", false) {
            void submit() { applySettings(player, ticker); }
        }.submit();
    }
    List<CompoundTag> records(MinecraftServer s) throws Exception {
        List<CompoundTag> result = new ArrayList<>();
        try (var files = Files.walk(s.getWorldPath(LevelResource.ROOT).resolve("data/dimparallel_factory_create_orders"))) {
            for (var path : files.filter(f -> f.toString().endsWith(".order")).toList()) { result.add(NbtIo.read(path)); }
        }
        return result;
    }
    void refreshDisplay(int expected) {
        refreshDisplay(new ItemStack(Items.IRON_INGOT), expected);
    }

    void refreshDisplay(ItemStack item, int expected) {
        new LogisticalStockRequestPacket(pos) {
            void submit() { applySettings(player, ticker); }
        }.submit();
        int visible=stockView.getLastClientsideStockSnapshotAsSummary().getCountOf(item);
        check(visible==expected,"display expected="+expected+" actual="+visible);
        System.out.println("ORDER_DISPLAY "+item+"="+visible);
    }

    int chest() {
        int total=0;
        for (var p : List.of(pos.north(),pos.south())) {
            total+=((ChestBlockEntity)a.getBlockEntity(p)).countItem(Items.IRON_INGOT);
        }
        return total;
    }
    int boxes() {
        var p = ((PackagerLinkBlockEntity)a.getBlockEntity(pos.above())).getPackager();
        var all = new ArrayList<>(p.queuedExitingPackages);
        all.add(new BigItemStack(p.heldBox,1));
        int total=0;
        for(var box : all) {
            var slots = PackageItem.getContents(box.stack);
            for(int i=0;i<slots.getSlots();i++) {
                var stack = slots.getStackInSlot(i);
                if(stack.is(Items.IRON_INGOT)) { total += stack.getCount()*box.count; }
            }
        }
        return total;
    }
    void server(ServerTickEvent.Post e) {
        var s=e.getServer();
        int t=s.getTickCount();
        try {
            if (mode.startsWith("queue-")) {
                recovery.tick(this, s, t);
                return;
            }
            if (mode.startsWith("ice-restock")) {
                iceRestock.tick(this, s, t);
                return;
            }
            if(t==4) {
                a=load(s,1); b=load(s,2);
                if (!Boolean.getBoolean("probe.twoOnly")) { c=load(s,3); }
            }
            if (mode.startsWith("fxnt-")) {
                controllerGauge.tick(this, s, t);
                return;
            }
            if (mode.startsWith("pulse-")) {
                requesterPulse.server(this, s, t);
                return;
            }
            if (mode.startsWith("gauge-isolation-")) {
                gaugeIsolation.tick(this, s, t);
                return;
            }
            if(t==15 && mode.equals("seed")) {
                for(var p:List.of(pos.north(),pos.south())) {
                    a.setBlockAndUpdate(p,Blocks.CHEST.defaultBlockState());
                    ((ChestBlockEntity)a.getBlockEntity(p)).setItem(0,new ItemStack(Items.IRON_INGOT,1));
                }
                handle(s,a,"setblock 5 86 -1 create:packager[facing=north]");
                handle(s,a,"setblock 5 87 -1 create:stock_link[face=floor]");
                network=((PackagerLinkBlockEntity)a.getBlockEntity(pos.above())).behaviour.freqId;
                for(var level : c == null ? List.of(b) : List.of(b,c)) {
                    handle(s,level,"setblock 5 86 -1 create:stock_ticker");
                    var stock=(StockTickerBlockEntity)level.getBlockEntity(pos);
                    stock.behaviour.freqId=network;
                    stock.setChanged();
                }
            }
            if(t==22) {
                ticker=(StockTickerBlockEntity)b.getBlockEntity(mode.equals("ab-stock-recipe-resume") ? pos.east(5) : pos);
                if (c != null) { second=(StockTickerBlockEntity)c.getBlockEntity(pos); }
                network=ticker.behaviour.freqId;
                player=new FakePlayer(mode.startsWith("ab-stock-same-") ? a : b,new GameProfile(owner,"OrderTester")) {
                    @Override public void sendSystemMessage(Component msg) {
                        last=msg.getString();
                        messages.add(last);
                        System.out.println("ORDER_MESSAGE "+last);
                        if (last.contains("已受理")) {
                            Pause.at("accepted");
                            if (mode.equals("clean-stop")) {
                                System.out.println("ORDER_PASS clean-stop");
                                s.halt(false);
                            }
                        }
                    }
                };
            }
            if(t==23) { online=player; }
            if (mode.startsWith("duplex-owner")) {
                duplex(s, t);
                return;
            }
            if (mode.startsWith("ab-stock-")) {
                twoFactoryStock.tick(this, s, t);
                return;
            }
            if (mode.equals("controller-link-devices")) {
                if (t == 430) {
                    handle(s, b, "setblock 6 86 -1 minecraft:stone");
                    handle(s, b, "setblock 6 87 -1 create:factory_gauge[face=floor]");
                    var board = (FactoryPanelBlockEntity)b.getBlockEntity(pos.east().above());
                    board.addPanel(PanelSlot.TOP_LEFT, network);
                    board.addPanel(PanelSlot.TOP_RIGHT, network);
                    var target = board.panels.get(PanelSlot.TOP_LEFT);
                    var input = board.panels.get(PanelSlot.TOP_RIGHT);
                    input.setFilter(new ItemStack(Items.IRON_INGOT));
                    target.setFilter(new ItemStack(Items.EMERALD));
                    target.recipeAddress = "native";
                    target.count = 1;
                    target.upTo = true;
                    target.recipeOutput = 1;
                    var key = input.getPanelPosition();
                    target.targetedBy.put(key, new FactoryPanelConnection(key, 1));
                    board.setChanged();
                }
                if (t == 600) {
                    playerOrder(1);
                }
                if (t == 730 || t == 1040) {
                    var board = (FactoryPanelBlockEntity)b.getBlockEntity(pos.east().above());
                    var panel = board.panels.get(PanelSlot.TOP_LEFT);
                    var rows = records(s);
                    boolean playerPacked = rows.stream().anyMatch(r -> r.hasUUID("owner") && r.getString("state").equals("packed"));
                    System.out.println("LINK_DEVICES tick=" + t + " nativeWaiting=" + panel.waitingForNetwork
                        + " nativePromises=" + panel.getPromised() + " playerPacked=" + playerPacked);
                    check(playerPacked && panel.waitingForNetwork == (t == 730)
                        && panel.getPromised() == (t == 730 ? 0 : 1), "native and manual request control");
                }
            }
            if (t == 60 && mode.equals("split-display")) {
                stockView = new StockTickerBlockEntity(ticker.getType(), pos, ticker.getBlockState());
                var limestone = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:limestone")));
                var ordinary = new com.simibubi.create.content.logistics.packager.InventorySummary();
                var accurate = new com.simibubi.create.content.logistics.packager.InventorySummary();
                ordinary.add(new ItemStack(Items.REDSTONE), 64);
                accurate.add(new ItemStack(Items.REDSTONE), 64);
                accurate.add(limestone, 1048576);
                LogisticsManager.SUMMARIES.put(network, ordinary);
                LogisticsManager.ACCURATE_SUMMARIES.put(network, accurate);
                refreshDisplay(limestone, 1048576);
                refreshDisplay(new ItemStack(Items.REDSTONE), 64);
                System.out.println("ORDER_PASS split-display");
                s.halt(false);
            }
            if (mode.equals("idle-display")) {
                if (t == 30) {
                    stockView = new StockTickerBlockEntity(ticker.getType(), pos, ticker.getBlockState());
                    refreshDisplay(1);
                    var link = (PackagerLinkBlockEntity)a.getBlockEntity(pos.above());
                    link.behaviour.setLazyTickRate(2000);
                    s.tickRateManager().setTickRate(120);
                }
                if (t == 560) {
                    check(chest() == 2 && boxes() == 0, "physical inventory changed while idle");
                    refreshDisplay(1);
                    ((PackagerLinkBlockEntity)a.getBlockEntity(pos.above())).behaviour.redstonePowerChanged(15);
                    check(LogisticallyLinkedBehaviour.getAllPresent(network, true).stream()
                        .noneMatch(link -> link.getWorld() == a), "redstone-disabled supplier still present");
                    ((PackagerLinkBlockEntity)a.getBlockEntity(pos.above())).behaviour.redstonePowerChanged(0);
                }
                if (t == 1050) {
                    refreshDisplay(1);
                    playerOrder(1);
                }
                if (t == 1080) {
                    refreshDisplay(0);
                    check(chest() == 1 && boxes() == 1, "idle link did not supply the order");
                    handle(s, a, "setblock 5 87 -1 air");
                }
                if (t == 1120) {
                    check(LogisticallyLinkedBehaviour.getAllPresent(network, false).stream()
                        .noneMatch(link -> link.getWorld() == a), "removed idle link still present");
                    System.out.println("ORDER_PASS idle-display");
                    s.halt(false);
                }
            }
            if(t==43 && ((mode.equals("gauge") || mode.equals("gauge-cut")) || mode.equals("restock"))) {
                var boardPos=pos.east().above();
                handle(s,b,"setblock 6 86 -1 "+(mode.equals("restock")?"create:packager[facing=north]":"minecraft:stone"));
                if(mode.equals("restock")) { b.setBlockAndUpdate(pos.east().south(),Blocks.CHEST.defaultBlockState()); }
                handle(s,b,"setblock 6 87 -1 create:factory_gauge[face=floor]");
                var board=(FactoryPanelBlockEntity)b.getBlockEntity(boardPos);
                board.addPanel(PanelSlot.TOP_LEFT,network);
                gauge=board.panels.get(PanelSlot.TOP_LEFT);
                gauge.setNetwork(network);
                gauge.setFilter(new ItemStack((mode.equals("gauge") || mode.equals("gauge-cut"))?Items.DIAMOND:Items.IRON_INGOT));
                gauge.count=1;
                gauge.upTo=true;
                gauge.recipeOutput=1;
                gauge.recipeAddress="gauge";
                if((mode.equals("gauge") || mode.equals("gauge-cut"))) {
                    board.addPanel(PanelSlot.TOP_RIGHT,network);
                    var input=board.panels.get(PanelSlot.TOP_RIGHT);
                    input.setNetwork(network);
                    input.setFilter(new ItemStack(Items.IRON_INGOT));
                    var key=input.getPanelPosition();
                    gauge.targetedBy.put(key,new FactoryPanelConnection(key,2));
                } else {
                    board.restocker=true;
                    check(board.getRestockedPackager()!=null,"restocker setup");
                }
                board.setChanged();
            }
            if (gauge != null && t > 43) { gauge = currentPanel(gauge); }
            if(t==125 && (mode.equals("gauge") || mode.equals("gauge-cut"))) {
                check(records(s).isEmpty() && boxes()==0 && gauge.getPromised()==0,"short recipe promise");
                gauge.targetedBy.values().iterator().next().amount=1;
                gauge.panelBE().setChanged();
                if(mode.equals("gauge-cut")) { s.saveEverything(false,true,true); }
            }
            if(t==270 && mode.equals("gauge-recover")) {
                var rows=records(s);
                check(rows.size()==2 && rows.stream().anyMatch(r->r.getString("state").equals("review"))
                    && rows.stream().anyMatch(r->r.getString("state").equals("packed")) && boxes()==1 && chest()==1,"existing gauge resumes on demand");
                System.out.println("ORDER_PASS gauge-recover"); s.halt(false);
            }
            if(t==270 && gauge!=null) {
                var rows=records(s);
                System.out.println("GAUGE_RESULT records="+rows+" promised="+gauge.getPromised()+" boxed="+boxes()+" satisfied="+gauge.satisfied+
                    " waiting="+gauge.waitingForNetwork+" filter="+gauge.getFilter()+" amount="+gauge.getAmount());
                check(rows.size()==1 && rows.getFirst().getString("state").equals("packed"),"gauge durable order");
                check(boxes()==1 && chest()==1 && gauge.getPromised()==1,"gauge real shipment and promises");
                System.out.println("ORDER_PASS "+mode); s.halt(false);
            }
            if(t==46 && (mode.equals("redstone") || mode.equals("redstone-full"))) {
                handle(s,b,"setblock 6 86 -1 create:redstone_requester");
                var d=(com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterBlockEntity)b.getBlockEntity(pos.east());
                d.behaviour.freqId=network;
                d.encodedRequest=order(3);
                d.encodedTargetAdress="line A";
                d.allowPartialRequests=mode.equals("redstone");
                d.triggerRequest();
                check(!d.lastRequestSucceeded,"device signalled shipment on submission");
            }
            if(t==87 && mode.startsWith("redstone")) {
                var d=(com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterBlockEntity)b.getBlockEntity(pos.east());
                boolean partial=mode.equals("redstone");
                check(d.lastRequestSucceeded==partial && boxes()==(partial?1:0) && chest()+boxes()==2,"redstone result");
                var rows=records(s);
                check(rows.size()==1 && rows.getFirst().getString("state").equals(partial?"partial":"short"),"redstone ledger");
                System.out.println("ORDER_PASS "+mode); s.halt(false);
            }
            if(t==63 && mode.equals("seed")) {
                check(chest()==2 && boxes()==0,"seed items");
                s.saveEverything(false,true,true);
                System.out.println("ORDER_PASS seed"); s.halt(false);
            }
            if(t==61 && (mode.equals("fault") || mode.equals("clean-stop") || mode.equals("partial"))) {
                playerOrder(mode.equals("partial")?3:1);
            }
            if(t==32 && mode.equals("forwarded")) {
                var contents=new net.neoforged.neoforge.items.ItemStackHandler(9);
                contents.setStackInSlot(0,new ItemStack(Items.COPPER_INGOT,4));
                parcel=PackageItem.containing(contents);
                PackageItem.addAddress(parcel,"old destination");
                ((ChestBlockEntity)a.getBlockEntity(pos.south())).setItem(1,parcel.copy());
            }
            if(t==61 && mode.equals("forwarded")) {
                var request=PackageOrderWithCrafts.simple(List.of(new BigItemStack(parcel.copy(),1),new BigItemStack(new ItemStack(Items.COPPER_INGOT),4)));
                new PackageOrderRequestPacket(pos,request,"new destination",false) {
                    void submit() { applySettings(player,ticker); }
                }.submit();
            }
            if(t==92 && mode.equals("forwarded")) {
                var rows=records(s);
                check(rows.size()==1 && rows.getFirst().getString("state").equals("partial"),"forwarded package state "+rows);
                var ops=s.registryAccess().createSerializationContext(NbtOps.INSTANCE);
                var quantities=com.simibubi.create.content.logistics.packager.InventorySummary.CODEC.parse(ops,rows.getFirst().getCompound("contents").get("items")).getOrThrow();
                check(quantities.getCountOf(parcel)==1 && quantities.getCountOf(new ItemStack(Items.COPPER_INGOT))==0,"forwarded physical counts");
                check(((ChestBlockEntity)a.getBlockEntity(pos.south())).getItem(1).isEmpty(),"forwarded extracted");
                var packed=((PackagerLinkBlockEntity)a.getBlockEntity(pos.above())).getPackager().heldBox;
                check(PackageItem.getContents(packed).getStackInSlot(0).getCount()==4,"forwarded contents");
                System.out.println("ORDER_PASS forwarded"); s.halt(false);
            }
            if(t==60 && mode.equals("display")) {
                stockView=new StockTickerBlockEntity(ticker.getType(),pos,ticker.getBlockState());
                refreshDisplay(1);
            }
            if(t==92 && mode.equals("display")) {
                refreshDisplay(0);
                check(boxes()==1 && chest()==1,"display agrees with actual output");
                System.out.println("ORDER_PASS display"); s.halt(false);
            }
            if(t==61 && (mode.equals("short") || mode.equals("display"))) {
                playerOrder(1);
                playerOrder(1);
            }
            if(t==92 && mode.equals("short")) {
                var rows=records(s);
                check(rows.size()==2 && boxes()==1 && chest()==1,"short actual");
                for(var row:rows) {
                    String id=row.getUUID("id").toString();
                    var statuses=messages.stream().filter(m -> m.contains(id)).toList();
                    String expected=row.getString("state").equals("short")?"未出包":"已打包并存盘";
                    check(statuses.size()==2 && statuses.get(0).contains("已受理") && statuses.get(1).contains(expected),"live status for "+id);
                }
                s.getCommands().performPrefixedCommand(player.createCommandSourceStack(),"factoryorders");
                check(rows.stream().filter(row->row.getString("state").equals("short")).count()==1,"short record");
                System.out.println("ORDER_PASS short"); s.halt(false);
            }
            if (mode.equals("opaque-input") || mode.equals("vault-input") || mode.equals("double-chest")) {
                var source = pos.south();
                if (t == 30) {
                    if (mode.equals("vault-input")) {
                        handle(s,a,"setblock 5 86 0 create:item_vault");
                        var vault = (com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity)a.getBlockEntity(source);
                        vault.getInventoryOfBlock().setStackInSlot(0,new ItemStack(Items.IRON_INGOT));
                    } else if (mode.equals("double-chest")) {
                        handle(s,a,"setblock 6 86 0 minecraft:chest[facing=north,type=right]");
                        handle(s,a,"setblock 5 86 0 minecraft:chest[facing=north,type=left]");
                        check(a.getBlockState(source).getValue(net.minecraft.world.level.block.ChestBlock.TYPE)
                            != net.minecraft.world.level.block.state.properties.ChestType.SINGLE, "chest did not join");
                        ((net.minecraft.world.Container)a.getBlockEntity(source)).setItem(0, ItemStack.EMPTY);
                        ((net.minecraft.world.Container)a.getBlockEntity(source.east())).setItem(0, new ItemStack(Items.IRON_INGOT));
                    } else {
                        a.setBlockAndUpdate(source, Blocks.HOPPER.defaultBlockState());
                        ((net.minecraft.world.Container)a.getBlockEntity(source)).setItem(0,new ItemStack(Items.IRON_INGOT));
                    }
                }
                if (t == 75) { playerOrder(1); }
                if (t == 180) {
                    var rows = records(s);
                    check(rows.size()==1 && rows.getFirst().getString("state").equals("packed") && boxes()==1, "storage backend shipment "+rows);
                    check(fallbackSeen == mode.equals("opaque-input"), "wrong checkpoint scope");
                    System.out.println("ORDER_PASS "+mode); s.halt(false);
                }
            }
            if (mode.equals("admission-burst") && t == 61) {
                int accepted = 0;
                for (int i = 0; i < 80; i++) {
                    if (cn.disy920.dimparallel_factory.logistics.CreateOrders.submit(ticker,order(1),"delivery A",player)) {
                        accepted++;
                    }
                }
                check(accepted > 0 && accepted <= 64 && boxes()==0 && chest()==2, "burst admission");
                check(messages.stream().anyMatch(m -> m.contains("繁忙")), "missing backpressure feedback");
                System.out.println("ORDER_PASS admission-burst");
                s.halt(false);
            }
            if (mode.startsWith("slow-")) {
                if (t == 61) { playerOrder(1); }
                if (diskPaused && pausedAt < 0) { pausedAt = t; }
                if (pausedAt >= 0 && t == pausedAt + 30) {
                    check(boxes() == (mode.equals("slow-flush") ? 1 : 0), "wrong shipment before disk ack");
                    check(messages.stream().noneMatch(m -> m.contains("已打包并存盘")), "early confirmation");
                    diskGate.complete(null);
                }
                if (pausedAt >= 0 && t == pausedAt + 65) {
                    check(boxes()==1 && chest()==1 && messages.stream().anyMatch(m -> m.contains("已打包并存盘")), "lost receipt");
                    System.out.println("ORDER_PASS "+mode); s.halt(false);
                }
            }
            if (mode.equals("verify") && t % 10 == 0) {
                System.out.println("RECOVERY_TICK t=" + t + " states=" + records(s).stream().map(r -> r.getString("state")).toList()
                    + " saves=" + FxntGaugeProbe.saves + " flushes=" + FxntGaugeProbe.flushes);
            }
            if (t==87 && (mode.equals("verify") || mode.equals("partial"))) {
                last=null;
                s.getCommands().performPrefixedCommand(player.createCommandSourceStack(),"factoryorders");
            }
            if(t==92 && (mode.equals("verify") || mode.equals("race") || mode.equals("partial"))) {
                if(error!=null) { throw new AssertionError(error); }
                var rows=records(s);
                int boxed=boxes();
                System.out.println("ORDER_OBSERVED chest="+chest()+" boxed="+boxed+" states="+rows.stream().map(r->r.getString("state")).toList());
                if (!Boolean.getBoolean("probe.torn")) { check(chest()+boxed==2,"conservation"); }
                else { check(chest()+boxed!=2,"fixture contains mixed chunk generations"); }
                if(mode.equals("race")) {
                    check(rows.size()==2 && rows.stream().filter(r->r.getString("state").equals("packed")).count()==1 &&
                        rows.stream().filter(r->r.getString("state").equals("short")).count()==1 && boxed==1,"race results");
                } else {
                    String expected=mode.equals("partial")?"partial":System.getProperty("probe.expect");
                    check(rows.size()==1 && rows.getFirst().getString("state").equals(expected),"order state "+expected);
                    check(rows.getFirst().getUUID("owner").equals(owner),"owner");
                    String word=switch(expected) {case "packed" -> "已打包并存盘"; case "partial" -> "部分打包并存盘"; default -> "待核对";};
                    check(last!=null && last.contains(word),"player-facing status "+word);
                    if(!expected.equals("review")) { check(boxed==1 && last.contains(expected.equals("partial")?"1/3":"1/1"),"actual receipt quantities"); }
                    if(expected.equals("review")) { check(!last.contains("已发货") && !last.contains("已打包并存盘"),"false success"); }
                }
                System.out.println("ORDER_PASS "+mode); s.halt(false);
            }
        } catch(Throwable ex) { ex.printStackTrace(); s.halt(false); }
    }
    void rendezvous(CountDownLatch latch) throws Exception {
        latch.countDown();
        check(latch.await(2,TimeUnit.SECONDS),"factories did not overlap");
    }
    void world(LevelTickEvent.Post e) {
        try {
            if (mode.startsWith("pulse-")) {
                requesterPulse.pulse(e);
                return;
            }
            if (mode.startsWith("duplex-owner") && a != null && a.getServer().getTickCount() == 70
                    && (e.getLevel() == a || e.getLevel() == b)) {
                boolean fromA = e.getLevel() == a;
                var item = new ItemStack(fromA ? Items.COPPER_INGOT : Items.IRON_INGOT);
                var order = PackageOrderWithCrafts.simple(List.of(new BigItemStack(item, 1)));
                check(cn.disy920.dimparallel_factory.logistics.CreateOrders.submit(fromA ? second : ticker, order, "other factory", null), "accept duplex order");
            }
            if(!mode.equals("race") || a==null || ticker==null) { return; }
            int t=a.getServer().getTickCount();
            if(t==37 && (e.getLevel()==a || e.getLevel()==b)) { rendezvous(overlap); }
            if(e.getLevel()==b && t>=25 && t<=60) {
                int count=ticker.getRecentSummary().getCountOf(new ItemStack(Items.IRON_INGOT));
                if(t==60) { check(count==1,"worker snapshot expected 1 got "+count); }
            }
            if(t==61 && (e.getLevel()==b || e.getLevel()==c)) {
                rendezvous(competing);
                var stock=e.getLevel()==b?ticker:second;
                check(stock.broadcastPackageRequest(LogisticallyLinkedBehaviour.RequestType.PLAYER,order(1),null,"race"),"accept both");
            }
        } catch(Throwable ex) { error=ex.toString(); }
    }

    private void duplex(MinecraftServer server, int t) throws Exception {
        if (error != null) { throw new AssertionError(error); }
        var sourceB = pos.east(3);
        if (t == 38) {
            for (var level : List.of(a,b)) {
                handle(server,level,"setblock 14 86 0 minecraft:barrel");
                handle(server,level,"setblock 14 86 -1 create:packager[facing=north]");
            }
            handle(server,b,"setblock 8 86 0 minecraft:chest");
            ((ChestBlockEntity)b.getBlockEntity(sourceB.south())).setItem(0,new ItemStack(Items.COPPER_INGOT,1));
            handle(server,b,"setblock 8 86 -1 create:packager[facing=north]");
            handle(server,b,"setblock 8 87 -1 create:stock_link[face=floor]");
            handle(server,a,"setblock 10 86 -1 create:stock_ticker");
            second=(StockTickerBlockEntity)a.getBlockEntity(pos.east(5));
            second.behaviour.freqId=((PackagerLinkBlockEntity)b.getBlockEntity(sourceB.above())).behaviour.freqId;
            check(!second.behaviour.freqId.equals(network),"two independent networks");
        }
        if (t > 70) {
            for (var source : List.of(a,b)) {
                var p=(com.simibubi.create.content.logistics.packager.PackagerBlockEntity)source.getBlockEntity(source==a?pos:sourceB);
                var dest=source==a?b:a;
                var receiver=(com.simibubi.create.content.logistics.packager.PackagerBlockEntity)dest.getBlockEntity(pos.east(9));
                var box=p.inventory.extractItem(0,1,true);
                if (!box.isEmpty() && receiver.inventory.insertItem(0,box,true).isEmpty()) {
                    check(receiver.inventory.insertItem(0,p.inventory.extractItem(0,1,false),false).isEmpty(),"duplex delivery");
                }
            }
        }
        if (t == 250) {
            var dest = pos.east(9).south();
            check(((net.minecraft.world.Container)a.getBlockEntity(dest)).countItem(Items.COPPER_INGOT)==1
                && ((net.minecraft.world.Container)b.getBlockEntity(dest)).countItem(Items.IRON_INGOT)==1,"both worlds received their order");
            var rows=records(server);
            check(rows.size()==2 && rows.stream().allMatch(r->r.getString("state").equals("packed")),"two durable receipts");
            if (mode.endsWith("-stale")) { check(restoreCopperAt > 0, "changed a queued supplier"); }
            System.out.println("ORDER_PASS " + mode);
            server.halt(false);
        }
    }

    private void beforeWorld(LevelTickEvent.Pre event) {
        if (!mode.equals("duplex-owner-stale") || !copperWasQueued || event.getLevel()!=b) { return; }
        var link=(PackagerLinkBlockEntity)b.getBlockEntity(pos.east(3).above());
        int tick=b.getServer().getTickCount();
        if (restoreCopperAt==0) {
            link.behaviour.redstonePower = 15;
            restoreCopperAt = tick+1;
        } else if (tick == restoreCopperAt) {
            check(((ChestBlockEntity)b.getBlockEntity(pos.east(3).south())).countItem(Items.COPPER_INGOT)==1,
                "disabled supplier must retain queued copper");
            link.behaviour.redstonePower = 0;
        }
    }
}
