package probe;

import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlock.PanelSlot;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlockEntity;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.packagerLink.LogisticsManager;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.items.IItemHandler;

final class BlueIceRestockProbe {
    private final ItemStack ice = new ItemStack(Items.BLUE_ICE);
    private final BlockPos source = new BlockPos(3, 87, 3);
    private final BlockPos sink = source.east(12);
    private FactoryPanelBehaviour panel;
    private PackagerBlockEntity sender;
    private PackagerBlockEntity receiver;
    private ItemStack inTransit = ItemStack.EMPTY;
    private int initialSource;
    private int consumed;

    private void place(OrderProbe probe, ServerLevel level, BlockPos pos, String state) {
        probe.handle(level.getServer(), level, "setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " " + state);
    }

    private int fill(IItemHandler storage, int amount) {
        int added = 0;
        for (int slot = 0; slot < storage.getSlots() && added < amount; slot++) {
            while (added < amount) {
                int offered = Math.min(64, amount - added);
                int inserted = offered - storage.insertItem(slot, ice.copyWithCount(offered), false).getCount();
                added += inserted;
                if (inserted < offered) {
                    break;
                }
            }
        }
        return added;
    }

    void tick(OrderProbe probe, MinecraftServer server, int tick) throws Exception {
        var level = server.overworld();
        boolean reopening = probe.mode.equals("ice-restock-drawer-reopen");
        if (tick == 20) {
            level.setChunkForced(0, 0, true);
            server.tickRateManager().setTickRate(60);
            if (reopening) {
                return;
            }
            for (var pos : java.util.List.of(source, sink)) {
                if (probe.mode.contains("drawer")) {
                    place(probe, level, pos.south(), "fxntstorage:oak_simple_storage_box");
                } else {
                    place(probe, level, pos.south().east(), "minecraft:chest[facing=north,type=right]");
                    place(probe, level, pos.south(), "minecraft:chest[facing=north,type=left]");
                }
                place(probe, level, pos, "create:packager[facing=north]");
            }
            place(probe, level, source.above(), "create:stock_link[face=floor]");
            if (probe.mode.contains("drawer")) {
                var box = level.getBlockEntity(source.south());
                var slots = (net.neoforged.neoforge.items.IItemHandlerModifiable)box.getClass().getMethod("getItemHandler").invoke(box);
                var upgrade = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
                    net.minecraft.resources.ResourceLocation.parse("fxntstorage:storage_box_capacity_upgrade"));
                for (int slot = 3; slot < slots.getSlots(); slot++) {
                    slots.setStackInSlot(slot, new ItemStack(upgrade));
                }
            }
        }
        if (tick == 60) {
            sender = (PackagerBlockEntity)level.getBlockEntity(source);
            receiver = (PackagerBlockEntity)level.getBlockEntity(sink);
            if (reopening) {
                panel = ((FactoryPanelBlockEntity)level.getBlockEntity(sink.above())).panels.get(PanelSlot.BOTTOM_RIGHT);
                initialSource = 31743;
                consumed = 64;
                OrderProbe.check(panel.count == 30 && panel.getFilter().is(Items.BLUE_ICE), "existing blue ice panel");
            } else {
                configurePanel(probe, level);
            }
        }
        if (tick >= 60) {
            serviceDeliveries(probe, server, tick, level, reopening);
        }
    }

    private void configurePanel(OrderProbe probe, ServerLevel level) {
        initialSource = fill(sender.targetInventory.getInventory(), 31743);
        int destination = fill(receiver.targetInventory.getInventory(), 1216);
        OrderProbe.check(initialSource >= 704 && destination == 1216, "fixture capacities " + initialSource + "," + destination);
        if (probe.mode.contains("drawer")) {
            OrderProbe.check(initialSource == 31743, "drawer did not accept 31743 blue ice: " + initialSource);
        }
        place(probe, level, sink.above(), "create:factory_gauge[face=floor]");
        var board = (FactoryPanelBlockEntity)level.getBlockEntity(sink.above());
        var link = (PackagerLinkBlockEntity)level.getBlockEntity(source.above());
        board.addPanel(PanelSlot.BOTTOM_RIGHT, link.behaviour.freqId);
        board.restocker = true;
        panel = board.panels.get(PanelSlot.BOTTOM_RIGHT);
        panel.setFilter(ice.copy());
        panel.upTo = false;
        panel.count = 30;
        panel.recipeAddress = "蜜牌-蓝冰";
        board.setChanged();
    }

    private void serviceDeliveries(OrderProbe probe, MinecraftServer server, int tick, ServerLevel level, boolean reopening) throws Exception {
        if (probe.mode.contains("drawer-unload")) {
            level.setChunkForced(4, 4, true);
            level.getChunk(4, 4).setUnsaved(true);
        }
        if (tick == 61 && net.neoforged.fml.ModList.get().isLoaded("factory_stock_diagnostic")) {
            probe.handle(server, level, "factorystock 15 88 3 minecraft:blue_ice");
            probe.handle(server, level, "factorystock 3 88 3 minecraft:blue_ice");
        }
        if (inTransit.isEmpty()) {
            inTransit = sender.inventory.extractItem(0, 1, false);
        }
        if (!inTransit.isEmpty()) {
            inTransit = receiver.inventory.insertItem(0, inTransit, false);
        }
        if (tick % 200 == 0) {
            int available = LogisticsManager.getStockOf(panel.network, ice, receiver.targetInventory.getIdentifiedInventory());
            int stock = panel.getLevelInStorage();
            System.out.println("ICE_RESTOCK tick=" + tick + " external=" + available + " destination=" + stock
                + " waiting=" + panel.waitingForNetwork + " promised=" + panel.getPromised()
                + " orders=" + probe.records(server).stream().map(row -> row.getString("state")).toList());
            if (stock == 1920 && available == initialSource - 704 - consumed && panel.getPromised() == 0) {
                if (reopening) {
                    var records = probe.records(server);
                    OrderProbe.check(records.size() == 2 && records.stream().anyMatch(row -> row.getString("state").equals("review"))
                        && records.stream().anyMatch(row -> row.getString("state").equals("packed")), "old receipt and one new shipment");
                }
                if (probe.mode.contains("drawer-unload")) {
                    if (consumed == 0) {
                        consumed = receiver.targetInventory.getInventory().extractItem(0, 64, false).getCount();
                        OrderProbe.check(consumed == 64, "second restock trigger");
                        if (probe.mode.endsWith("-legacy")) {
                            OrderProbe.check(probe.records(server).stream().anyMatch(row -> row.getString("state").equals("review")),
                                "legacy fixture must reproduce ambiguous receipt");
                            level.getBlockEntity(sink.south()).setChanged();
                            server.saveEverything(false, true, true);
                            System.out.println("ORDER_PASS " + probe.mode);
                            server.halt(false);
                        }
                        return;
                    }
                    OrderProbe.check(!OrderProbe.fallbackSeen, "scanned unrelated chunks for a local drawer");
                    OrderProbe.check(probe.records(server).stream().noneMatch(row -> row.getString("state").equals("review")),
                        "drawer shipment requires review");
                }
                System.out.println("ORDER_PASS " + probe.mode);
                server.halt(false);
            }
            if (tick >= 2400) {
                throw new AssertionError("restock did not fill 30 stacks");
            }
        }
    }
}
