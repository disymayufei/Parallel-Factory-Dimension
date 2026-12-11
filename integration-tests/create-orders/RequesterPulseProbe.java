package probe;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.logistics.BigItemStack;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.packagerLink.LogisticsManager;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterBlockEntity;
import com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterConfigurationPacket;
import com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterMenu;
import com.simibubi.create.content.logistics.stockTicker.PackageOrderRequestPacket;
import com.simibubi.create.content.logistics.stockTicker.PackageOrderWithCrafts;
import com.simibubi.create.content.logistics.stockTicker.StockTickerBlockEntity;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

final class RequesterPulseProbe {
    private final BlockPos source = new BlockPos(3, 89, 3);
    private BlockPos target = source.east(6);
    private ServerLevel requesterLevel;
    private RedstoneRequesterBlockEntity requester;
    private PackagerBlockEntity packager;
    private ChestBlockEntity chest;
    private ChestBlockEntity secondChest;
    private PackagerBlockEntity secondPackager;
    private IFluidHandler tank;
    private ItemStack filter;
    private int amount;
    private StockTickerBlockEntity background;

    void server(OrderProbe probe, MinecraftServer server, int tick) throws Exception {
        if (tick == 35) {
            boolean water = probe.mode.contains("water");
            boolean forwarded = probe.mode.contains("parcel");
            requesterLevel = List.of(probe.mode.split("-")).contains("main") ? server.overworld() : probe.b;
            var supply = probe.mode.contains("cross") ? probe.a : requesterLevel;
            requesterLevel.setChunkForced(0, 0, true);
            boolean split = probe.mode.contains("split");
            var secondLevel = probe.mode.contains("twolevels") ? server.overworld() : supply;
            var second = source.east(3);
            if (probe.mode.contains("programmed")) {
                target = new BlockPos(15, source.getY(), source.getZ());
                requesterLevel.setChunkForced(1, 0, true);
                requesterLevel.getChunk(1, 0);
            }
            if (probe.mode.endsWith("-reopen")) {
                requester = (RedstoneRequesterBlockEntity)requesterLevel.getBlockEntity(target);
                packager = (PackagerBlockEntity)supply.getBlockEntity(source);
                chest = (ChestBlockEntity)supply.getBlockEntity(source.south());
                var entry = requester.encodedRequest.stacks().getFirst();
                filter = entry.stack;
                amount = entry.count;
                OrderProbe.check(amount == (split ? 75 : 3) && filter.is(Items.IRON_INGOT)
                    && requester.encodedTargetAdress.equals("pulse"), "persisted request");
                if (split) {
                    secondChest = (ChestBlockEntity)secondLevel.getBlockEntity(second.south());
                    secondPackager = (PackagerBlockEntity)secondLevel.getBlockEntity(second);
                }
                return;
            }
            if (water) {
                probe.handle(server, supply, "setblock 3 89 4 create:fluid_tank");
                probe.handle(server, supply, "setblock 3 89 3 fluidlogistics:fluid_packager[facing=north]");
                tank = supply.getCapability(Capabilities.FluidHandler.BLOCK, source.south(), Direction.NORTH);
                OrderProbe.check(tank.fill(new FluidStack(Fluids.WATER, 4000), IFluidHandler.FluidAction.EXECUTE) == 4000, "fill");
                filter = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("fluidlogistics:fluid_proxy/minecraft/water")));
                amount = 1000;
            } else {
                supply.setBlockAndUpdate(source.south(), Blocks.CHEST.defaultBlockState());
                chest = (ChestBlockEntity)supply.getBlockEntity(source.south());
                if (forwarded) {
                    var contents = new ItemStackHandler(9);
                    contents.setStackInSlot(0, new ItemStack(Items.DIAMOND, 2));
                    filter = PackageItem.containing(contents);
                    PackageItem.addAddress(filter, "original");
                    chest.setItem(0, filter.copy());
                    amount = 1;
                } else {
                    filter = new ItemStack(Items.IRON_INGOT);
                    chest.setItem(0, new ItemStack(Items.IRON_INGOT, 64));
                    amount = 3;
                }
                probe.handle(server, supply, "setblock 3 89 3 create:packager[facing=north]");
            }
            probe.handle(server, supply, "setblock 3 90 3 create:stock_link[face=floor]");
            var link = (PackagerLinkBlockEntity)supply.getBlockEntity(source.above());
            packager = link.getPackager();
            if (split) {
                secondLevel.setChunkForced(0, 0, true);
                secondLevel.setBlockAndUpdate(second.south(), Blocks.CHEST.defaultBlockState());
                secondChest = (ChestBlockEntity)secondLevel.getBlockEntity(second.south());
                secondChest.setItem(0, new ItemStack(Items.IRON_INGOT, 48));
                probe.handle(server, secondLevel, "setblock 6 89 3 create:packager[facing=north]");
                probe.handle(server, secondLevel, "setblock 6 90 3 create:stock_link[face=floor]");
                var otherLink = (PackagerLinkBlockEntity)secondLevel.getBlockEntity(second.above());
                otherLink.behaviour.freqId = link.behaviour.freqId;
                otherLink.setChanged();
                secondPackager = otherLink.getPackager();
                amount = 75;
            }
            if (probe.mode.contains("programmed")) {
                var terminalLevel = probe.mode.contains("programmain") ? server.overworld() : requesterLevel;
                placeProgrammed(probe, server, terminalLevel, link);
                return;
            }
            probe.handle(server, requesterLevel, "setblock 9 89 3 create:redstone_requester");
            requester = (RedstoneRequesterBlockEntity)requesterLevel.getBlockEntity(target);
            requester.behaviour.freqId = link.behaviour.freqId;
            var player = new FakePlayer(requesterLevel, new GameProfile(probe.owner, "PulseTester"));
            var menu = RedstoneRequesterMenu.create(1, player.getInventory(), requester);
            menu.ghostInventory.setStackInSlot(0, filter.copy());
            menu.removed(player);
            class Configuration extends RedstoneRequesterConfigurationPacket {
                Configuration() {
                    super(target, "pulse", false, List.of(amount));
                }
                void apply() {
                    applySettings(player, requester);
                }
            }
            new Configuration().apply();
            OrderProbe.check(requester.encodedRequest.stacks().size() == 1
                && requester.encodedRequest.stacks().getFirst().count == amount, "menu configuration");
            requester.setChanged();
            if (probe.mode.equals("pulse-iron-busy")) {
                probe.handle(server, requesterLevel, "setblock 10 89 8 create:stock_ticker");
                background = (StockTickerBlockEntity)requesterLevel.getBlockEntity(new BlockPos(10, 89, 8));
                background.behaviour.freqId = requester.behaviour.freqId;
            }
        }
        if (tick == 75 && probe.mode.endsWith("-save")) {
            System.out.println("ORDER_PASS " + probe.mode);
            server.halt(false);
            return;
        }
        if (tick == 75 && !probe.mode.contains("cold")) {
            int stock = LogisticsManager.getSummaryOfNetwork(requester.behaviour.freqId, true).getCountOf(filter);
            System.out.println("PULSE_STOCK " + probe.mode + " available=" + stock + " requested=" + amount);
            OrderProbe.check(stock >= amount, "test supply missing");
        }
        if (tick >= 200 && tick % 20 == 0) {
            var rows = probe.records(server);
            if (background != null) {
                rows = rows.stream().filter(row -> row.getBoolean("redstone")).toList();
            }
            // Journal and chunk writes complete asynchronously on shared CI machines.
            if (tick < 800 && (rows.isEmpty() || rows.size() == 1 &&
                List.of("queued", "packing", "checkpoint").contains(rows.getFirst().getString("state")))) {
                return;
            }
            int remaining = tank == null ? chest.getItem(0).getCount() : tank.getFluidInTank(0).getAmount();
            if (secondChest != null) {
                remaining += secondChest.getItem(0).getCount();
            }
            System.out.println("PULSE_RESULT " + probe.mode + " succeeded=" + requester.lastRequestSucceeded + " remaining=" + remaining
                + " output=" + packager.heldBox + " queue=" + packager.queuedExitingPackages.size() + " rows=" + rows);
            int expected = secondChest != null ? 112 - amount : tank != null ? 3000 : PackageItem.isPackage(filter) ? 0 : 61;
            if (secondPackager != null) {
                OrderProbe.check(packedIron(packager) + packedIron(secondPackager) == amount, "split shipment contents");
            }
            if (background != null) {
                OrderProbe.check(packedIron(packager) == amount && packager.queuedExitingPackages.isEmpty(), "single pulse shipment");
            }
            OrderProbe.check(remaining == expected && !packager.heldBox.isEmpty() && rows.size() == 1
                && rows.getFirst().getString("state").equals("packed") && requester.lastRequestSucceeded, "pulse failed");
            System.out.println("ORDER_PASS " + probe.mode);
            server.halt(false);
        }
    }

    private void placeProgrammed(OrderProbe probe, MinecraftServer server, ServerLevel terminalLevel, PackagerLinkBlockEntity link) throws java.io.IOException {
        var tickerPos = new BlockPos(10, 89, 4);
        probe.handle(server, terminalLevel, "setblock 10 89 4 create:stock_ticker");
        var ticker = (StockTickerBlockEntity)terminalLevel.getBlockEntity(tickerPos);
        ticker.behaviour.freqId = link.behaviour.freqId;
        ticker.setChanged();
        var profile = new GameProfile(new java.util.UUID(0, 2), "PulseTester");
        var player = new FakePlayer(terminalLevel, profile);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllBlocks.REDSTONE_REQUESTER.asStack());
        var order = PackageOrderWithCrafts.simple(List.of(new BigItemStack(filter.copy(), amount)));
        new PackageOrderRequestPacket(tickerPos, order, "pulse", true) {
            void program() { applySettings(player, ticker); }
        }.program();
        var installer = new FakePlayer(requesterLevel, profile);
        if (requesterLevel != server.overworld()) {
            cn.disy920.dimparallel_factory.factory.FactoryRuntime.require(server).setPermission(
                requesterLevel.dimension().location().toString(), new java.util.UUID(0, 2), installer.getUUID(), "place_block", true);
        }
        installer.setPos(target.getX() - 2, target.getY(), target.getZ());
        installer.setItemInHand(InteractionHand.MAIN_HAND, player.getMainHandItem().copy());
        var base = target.below();
        requesterLevel.setBlockAndUpdate(base, Blocks.STONE.defaultBlockState());
        var hit = new BlockHitResult(Vec3.atCenterOf(base).add(0, 0.5, 0), Direction.UP, base, false);
        var context = new UseOnContext(installer, InteractionHand.MAIN_HAND, hit);
        var placed = installer.getMainHandItem().useOn(context);
        requester = (RedstoneRequesterBlockEntity)requesterLevel.getBlockEntity(target);
        OrderProbe.check(placed.consumesAction() && requester != null, "place programmed requester: " + placed);
        OrderProbe.check(requester.behaviour.freqId.equals(link.behaviour.freqId) && requester.encodedRequest.stacks().size() == 1
            && requester.encodedRequest.stacks().getFirst().count == amount && requester.encodedTargetAdress.equals("pulse"), "programmed request");
    }

    private static int packedIron(PackagerBlockEntity machine) {
        int count = ironIn(machine.heldBox);
        for (var box : machine.queuedExitingPackages) {
            count += box.count * ironIn(box.stack);
        }
        return count;
    }

    private static int ironIn(ItemStack box) {
        var slots = PackageItem.getContents(box);
        int count = 0;
        for (int i = 0; i < slots.getSlots(); i++) {
            var item = slots.getStackInSlot(i);
            if (item.is(Items.IRON_INGOT)) {
                count += item.getCount();
            }
        }
        return count;
    }

    void pulse(LevelTickEvent.Post e) {
        if (requester == null || e.getLevel() != requesterLevel) {
            return;
        }
        int tick = requesterLevel.getServer().getTickCount();
        if (tick == 85) {
            if (background != null) {
                var otherOrder = PackageOrderWithCrafts.simple(List.of(new BigItemStack(new ItemStack(Items.STICK), 1)));
                int accepted = 0;
                while (accepted < 65 && cn.disy920.dimparallel_factory.logistics.CreateOrders.submit(background, otherOrder, "background", null)) {
                    accepted++;
                }
                OrderProbe.check(accepted > 0 && accepted <= 64, "storage queue did not fill");
                System.out.println("PULSE_BUSY backgroundAccepted=" + accepted);
            }
            requesterLevel.setBlockAndUpdate(target.east(), Blocks.REDSTONE_BLOCK.defaultBlockState());
            System.out.println("PULSE_EDGE thread=" + Thread.currentThread().getName() + " powered=" + requesterLevel.hasNeighborSignal(target));
        } else if (tick == 86) {
            requesterLevel.removeBlock(target.east(), false);
        }
    }
}
