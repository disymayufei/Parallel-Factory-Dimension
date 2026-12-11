package probe;

import com.simibubi.create.Create;
import com.simibubi.create.content.logistics.BigItemStack;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlock.PanelSlot;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlockEntity;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelConnection;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.packagerLink.LogisticsManager;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import com.simibubi.create.content.logistics.stockTicker.*;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

/** Compare gauge stock and parcels with the physical contents of continuously loaded suppliers. */
final class TwoFactoryStockProbe {
    private final ItemStack iron = new ItemStack(Items.IRON_INGOT);
    private final ItemStack copper = new ItemStack(Items.COPPER_INGOT);
    private BlockPos bPack;
    private BlockPos receiver;
    private FactoryPanelBehaviour ironGauge;
    private FactoryPanelBehaviour copperGauge;
    private FactoryPanelBehaviour recipe;
    private ItemStack parcel = ItemStack.EMPTY;
    private com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity vault;
    private int firstMismatch;
    private int recovered;

    void tick(OrderProbe p, MinecraftServer server, int t) throws Exception {
        boolean fixed = p.mode.contains("recipe");
        boolean resume = p.mode.equals("ab-stock-recipe-resume");
        if (t == 38) {
            OrderProbe.check(p.c == null, "fixture requires a fresh, two-factory seed");
            server.tickRateManager().setTickRate(75);
            bPack = p.mode.contains("offset") ? p.pos.east() : p.pos;
            receiver = p.pos.east(8);
            if (resume) {
                var board = (FactoryPanelBlockEntity)p.b.getBlockEntity(p.ticker.getBlockPos().above());
                ironGauge = board.panels.get(PanelSlot.TOP_LEFT);
                copperGauge = board.panels.get(PanelSlot.TOP_RIGHT);
                recipe = board.panels.get(PanelSlot.BOTTOM_LEFT);
                OrderProbe.check(recipe.count == 8 && recipe.network.equals(p.network), "saved recipe and network");
                return;
            }
            box(p.a, p.pos.south()).setItem(0, iron.copyWithCount(64));
            p.b.setBlockAndUpdate(p.pos, Blocks.AIR.defaultBlockState());
            if (p.mode.startsWith("ab-stock-same-")) {
                p.b = p.a;
                bPack = p.pos.east(3);
                OrderProbe.check(p.player.serverLevel() == p.b, "requester must be in the supplier world");
            }
            var tickerPos = p.pos.east(5);
            place(p, p.b, tickerPos, "create:stock_ticker");
            p.ticker = (StockTickerBlockEntity)p.b.getBlockEntity(tickerPos);
            p.ticker.behaviour.freqId = p.network;
            p.ticker.setChanged();
            place(p, p.b, receiver.south(), "minecraft:barrel");
            place(p, p.b, receiver, "create:packager[facing=north]");
            configureBoard(p, fixed);
            if (fixed) {
                box(p.a, p.pos.south()).setItem(0, iron.copyWithCount(32));
                box(p.a, p.pos.south()).setItem(1, copper.copyWithCount(1));
                addSupplier(p);
                box(p.b, bPack.south()).setItem(0, copper.copyWithCount(32));
                box(p.b, bPack.south()).setItem(1, iron.copyWithCount(1));
                if (p.mode.contains("refill")) {
                    place(p, p.a, p.pos.south(), "create:item_vault");
                    vault = (com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity)p.a.getBlockEntity(p.pos.south());
                    vault.getInventoryOfBlock().setStackInSlot(0, iron.copyWithCount(2));
                    box(p.b, bPack.south()).setItem(1, ItemStack.EMPTY);
                }
            }
        }
        if (p.mode.equals("ab-stock-same-snapshot")) {
            if (t == 99) {
                // Start a fresh ordinary-cache interval immediately before inserting real stock.
                LogisticsManager.SUMMARIES.invalidate(p.network);
                copperGauge.getLevelInStorage();
                box(p.a, p.pos.south()).setItem(1, copper.copyWithCount(64));
            }
            if (t >= 100 && t <= 150) {
                int exact = LogisticsManager.getSummaryOfNetwork(p.network, true).getCountOf(copper);
                int shown = copperGauge.getLevelInStorage();
                if (firstMismatch == 0 && exact == 64 && shown == 0) {
                    firstMismatch = t;
                }
                if (firstMismatch != 0 && recovered == 0 && shown == 64) {
                    recovered = t;
                }
                if (t == 150) {
                    OrderProbe.check(firstMismatch != 0 && recovered > firstMismatch && shown == 64,
                        "ordinary and accurate cache lifetimes: mismatch=" + firstMismatch + " recovered=" + recovered);
                    System.out.println("ORDER_PASS " + p.mode + " mismatch=" + firstMismatch + " recovered=" + recovered);
                    server.halt(false);
                }
            }
            return;
        }
        if (t == 120 && !resume) {
            if (fixed) { recipe.count = 8; }
            else { request(p, false); }
        }
        if (t >= 121) {
            if (parcel.isEmpty()) {
                parcel = pack(p.a, p.pos).inventory.extractItem(0, 1, false);
            }
            if (parcel.isEmpty() && (fixed || t > 320)) {
                parcel = pack(p.b, bPack).inventory.extractItem(0, 1, false);
            }
            if (parcel.isEmpty() && p.mode.contains("shared") && t > 320) {
                parcel = pack(p.a, p.pos.south(2)).inventory.extractItem(0, 1, false);
            }
            if (!parcel.isEmpty()) {
                parcel = pack(p.b, receiver).inventory.insertItem(0, parcel, false);
            }
        }
        if (fixed) {
            if (t == 300 && p.mode.endsWith("-owner") && p.a != p.b) {
                var routes = cn.disy920.dimparallel_factory.core.CreateLogisticsRoutes.LOADED.remoteSources();
                OrderProbe.check(!routes.getOrDefault(p.b, java.util.Set.of()).contains(p.a),
                    "an idle native gauge must not serialize the two world ticks");
            }
            if (vault != null) {
                if (t == 1200) {
                    OrderProbe.check(received(p, Items.IRON_INGOT) == 2 && received(p, Items.COPPER_INGOT) == 2
                        && ironGauge.getLevelInStorage() == 0 && !recipe.waitingForNetwork, "recipe did not exhaust its iron");
                    var input = p.a.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,
                        p.pos.south(), net.minecraft.core.Direction.UP);
                    int slot = input.getSlots() - 1;
                    OrderProbe.check(input.insertItem(slot, iron.copyWithCount(30), false).isEmpty(), "vault refill rejected");
                    System.out.println("REFILL tick=" + t + " slot=" + slot + " inserted=30");
                }
                if (t == 3600) {
                    int deliveredIron = received(p, Items.IRON_INGOT);
                    int deliveredCopper = received(p, Items.COPPER_INGOT);
                    int reported = ironGauge.getLevelInStorage();
                    System.out.println("REFILL delivered=" + deliveredIron + "," + deliveredCopper + " gauge=" + reported
                        + " packager=" + pack(p.a, p.pos).getAvailableItems().getCountOf(iron) + " waiting=" + recipe.waitingForNetwork);
                    OrderProbe.check(deliveredIron == 8 && deliveredCopper == 8 && reported == 24
                        && copperGauge.getLevelInStorage() == 24, "recipe failed to resume after vault refill");
                    System.out.println("ORDER_PASS " + p.mode);
                    server.halt(false);
                }
                return;
            }
            if (t >= 300 && t % 300 == 0) {
                if (p.mode.equals("ab-stock-recipe-legacy")) {
                    if (t == 1500) {
                        int sent = received(p, Items.IRON_INGOT);
                        OrderProbe.check(sent > 0 && sent <= 2 && sent == received(p, Items.COPPER_INGOT)
                            && (ironGauge.getLevelInStorage() == 0 || copperGauge.getLevelInStorage() == 0), "legacy order stalled");
                        System.out.println("ORDER_PASS " + p.mode + " stalled=" + sent + "/8");
                        server.halt(false);
                    }
                    return;
                }
                sample(p, t);
                System.out.println("AB_RECIPE promised=" + recipe.getPromised() + " target=" + recipe.count
                    + " remainingIron=" + (box(p.a, p.pos.south()).countItem(Items.IRON_INGOT) + box(p.b, bPack.south()).countItem(Items.IRON_INGOT))
                    + " remainingCopper=" + (box(p.a, p.pos.south()).countItem(Items.COPPER_INGOT) + box(p.b, bPack.south()).countItem(Items.COPPER_INGOT)));
            }
            if (p.mode.endsWith("-rebuild") && t == 1500) {
                p.b.setBlockAndUpdate(p.ticker.getBlockPos().above(), Blocks.AIR.defaultBlockState());
                configureBoard(p, true);
                recipe.count = 8;
                System.out.println("AB_REBUILT fresh panels, same recipe and coordinates");
            }
            if (t == 3600) {
                int quantity = received(p, Items.IRON_INGOT);
                OrderProbe.check(quantity == received(p, Items.COPPER_INGOT) && quantity >= 1, "recipe shipment");
                int onHand = box(p.a, p.pos.south()).countItem(Items.IRON_INGOT) + box(p.b, bPack.south()).countItem(Items.IRON_INGOT);
                int onHandCopper = box(p.a, p.pos.south()).countItem(Items.COPPER_INGOT) + box(p.b, bPack.south()).countItem(Items.COPPER_INGOT);
                OrderProbe.check(onHand + quantity == 33 && onHandCopper + quantity == 33, "conservation");
                OrderProbe.check(quantity == 8 && ironGauge.getLevelInStorage() == onHand
                    && copperGauge.getLevelInStorage() == onHandCopper, "all eight recipe requests and final network stock");
                System.out.println("ORDER_PASS " + p.mode);
                server.halt(false);
            }
            return;
        }
        if (t == 300) {
            OrderProbe.check(received(p, Items.IRON_INGOT) == 1 && ironGauge.getLevelInStorage() == 63, "first working order");
            System.out.println("AB_BEFORE iron=63 received=1");
        }
        if (t == 320) {
            addSupplier(p);
            box(p.b, bPack.south()).setItem(0, copper.copyWithCount(64));
            if (p.mode.contains("shared")) {
                var rear = p.pos.south(2);
                place(p, p.a, rear, "create:packager[facing=south]");
                addLink(p, p.a, rear);
            }
        }
        if (t >= 500 && t <= 2300 && t % 300 == 0) {
            sample(p, t);
            request(p, true);
        }
        if (t == 2550) {
            sample(p, t);
            int a = box(p.a, p.pos.south()).countItem(Items.IRON_INGOT);
            int b = box(p.b, bPack.south()).countItem(Items.COPPER_INGOT);
            OrderProbe.check(a + received(p, Items.IRON_INGOT) == 64 && b + received(p, Items.COPPER_INGOT) == 64,
                "contents did not balance across source and delivery");
            var rows = p.records(server);
            System.out.println("AB_ORDERS " + rows.stream().map(row -> row.getString("state")).toList());
            long full = rows.stream().filter(row -> row.getString("state").equals("packed")).count();
            OrderProbe.check(rows.size() == 7 && full == 7, "two-factory receipts");
            System.out.println("ORDER_PASS " + p.mode);
            server.halt(false);
        }
    }

    private void configureBoard(OrderProbe p, boolean fixed) {
        var boardPos = p.ticker.getBlockPos().above();
        place(p, p.b, boardPos, "create:factory_gauge[face=floor]");
        var board = (FactoryPanelBlockEntity)p.b.getBlockEntity(boardPos);
        board.addPanel(PanelSlot.TOP_LEFT, p.network);
        board.addPanel(PanelSlot.TOP_RIGHT, p.network);
        ironGauge = board.panels.get(PanelSlot.TOP_LEFT);
        copperGauge = board.panels.get(PanelSlot.TOP_RIGHT);
        ironGauge.setFilter(iron.copy());
        copperGauge.setFilter(copper.copy());
        board.setChanged();
        if (fixed) {
            board.addPanel(PanelSlot.BOTTOM_LEFT, p.network);
            recipe = board.panels.get(PanelSlot.BOTTOM_LEFT);
            recipe.setFilter(new ItemStack(Items.DIAMOND));
            recipe.upTo = true;
            recipe.recipeAddress = "audit";
            recipe.recipeOutput = 1;
            for (var input : List.of(ironGauge, copperGauge)) {
                var key = input.getPanelPosition();
                recipe.targetedBy.put(key, new FactoryPanelConnection(key, 1));
            }
            board.setChanged();
        }
    }

    private void addSupplier(OrderProbe p) {
        place(p, p.b, bPack.south(), "minecraft:chest");
        place(p, p.b, bPack, "create:packager[facing=north]");
        addLink(p, p.b, bPack);
    }

    private void addLink(OrderProbe p, ServerLevel level, BlockPos packager) {
        place(p, level, packager.above(), "create:stock_link[face=floor]");
        var link = (PackagerLinkBlockEntity)level.getBlockEntity(packager.above());
        link.behaviour.freqId = p.network;
        link.setChanged();
    }

    private void sample(OrderProbe p, int t) {
        var ai = pack(p.a, p.pos).targetInventory.getIdentifiedInventory().identifier();
        var bi = pack(p.b, bPack).targetInventory.getIdentifiedInventory().identifier();
        var net = Create.LOGISTICS.logisticsNetworks.get(p.network);
        var summary = LogisticsManager.getSummaryOfNetwork(p.network, true);
        var normal = LogisticsManager.getSummaryOfNetwork(p.network, false);
        var first = box(p.a, p.pos.south());
        var second = box(p.b, bPack.south());
        int a = first.countItem(Items.IRON_INGOT) + second.countItem(Items.IRON_INGOT);
        int b = first.countItem(Items.COPPER_INGOT) + second.countItem(Items.COPPER_INGOT);
        System.out.println("AB_SAMPLE tick=" + t + " idA=" + ai + " idB=" + bi + " equal=" + ai.equals(bi)
            + " registered=" + net.totalLinks.size() + " loaded=" + net.loadedLinks.size()
            + " physical=" + a + "," + b + " accurate=" + summary.getCountOf(iron) + "," + summary.getCountOf(copper)
            + " ordinary=" + normal.getCountOf(iron) + "," + normal.getCountOf(copper)
            + " packagerA_iron=" + pack(p.a, p.pos).getAvailableItems().getCountOf(iron)
            + " packagerB_copper=" + pack(p.b, bPack).getAvailableItems().getCountOf(copper)
            + " gauge=" + ironGauge.getLevelInStorage() + "," + copperGauge.getLevelInStorage()
            + " waiting=" + ironGauge.waitingForNetwork + " received=" + received(p, Items.IRON_INGOT) + "," + received(p, Items.COPPER_INGOT));
        boolean shared = p.mode.contains("shared");
        OrderProbe.check(net.loadedLinks.containsAll(net.totalLinks) && net.totalLinks.size() == (shared ? 3 : 2), "network membership changed");
        OrderProbe.check(!ironGauge.waitingForNetwork && !copperGauge.waitingForNetwork, "gauges waiting for network");
        if (!p.mode.contains("recipe")) {
            OrderProbe.check(summary.getCountOf(iron) == a && summary.getCountOf(copper) == b
                && ironGauge.getLevelInStorage() == a && copperGauge.getLevelInStorage() == b, "visible stock differs from physical stock");
        }
        var fromA = pack(p.a, p.pos).targetInventory.getIdentifiedInventory();
        OrderProbe.check(!pack(p.b, bPack).isTargetingSameInventory(fromA), "remote chest excluded as local inventory");
        if (shared) {
            OrderProbe.check(pack(p.a, p.pos.south(2)).isTargetingSameInventory(fromA), "same chest no longer excluded");
        }
    }

    private void request(OrderProbe p, boolean mixed) {
        var items = mixed ? List.of(new BigItemStack(iron.copy(), 1), new BigItemStack(copper.copy(), 1))
            : List.of(new BigItemStack(iron.copy(), 1));
        new PackageOrderRequestPacket(p.ticker.getBlockPos(), PackageOrderWithCrafts.simple(items), "audit", false) {
            void send() { applySettings(p.player, p.ticker); }
        }.send();
    }

    private int received(OrderProbe p, Item item) {
        return ((net.minecraft.world.Container)p.b.getBlockEntity(receiver.south())).countItem(item);
    }

    private static ChestBlockEntity box(ServerLevel level, BlockPos pos) {
        return (ChestBlockEntity)level.getBlockEntity(pos);
    }

    private static PackagerBlockEntity pack(ServerLevel level, BlockPos pos) {
        return (PackagerBlockEntity)level.getBlockEntity(pos);
    }

    private static void place(OrderProbe p, ServerLevel level, BlockPos pos, String block) {
        p.handle(level.getServer(), level, "setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " " + block);
    }
}
