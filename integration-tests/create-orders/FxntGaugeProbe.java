package probe;

import cn.disy920.dimparallel_factory.logistics.CreateOrders;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.content.logistics.factoryBoard.*;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlock.PanelSlot;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.items.IItemHandler;
import static probe.OrderProbe.check;

public final class FxntGaugeProbe {
    public static final AtomicInteger effects = new AtomicInteger();
    public static final AtomicInteger saves = new AtomicInteger();
    public static final AtomicInteger flushes = new AtomicInteger();
    public static final AtomicInteger witnesses = new AtomicInteger();
    private final BlockPos gauge = new BlockPos(-14, 64, 5);
    private FactoryPanelBehaviour output;
    private IItemHandler inventory;
    private long requestTime;
    private int firstCommit;
    private final FactoryPanelBehaviour[] paired = new FactoryPanelBehaviour[2];

    private void place(OrderProbe probe, ServerLevel level, BlockPos pos, String type) {
        probe.handle(level.getServer(), level, "setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " " + type);
    }

    private int stock() {
        int count = 0;
        for (int i = 0; i < inventory.getSlots(); i++) {
            var stack = inventory.getStackInSlot(i);
            if (stack.is(Items.IRON_INGOT)) { count += stack.getCount(); }
        }
        return count;
    }

    void tick(OrderProbe probe, MinecraftServer server, int tick) throws Exception {
        if (tick < 5) { return; }
        if (probe.mode.equals("fxnt-pair")) {
            pair(probe, server, tick);
            return;
        }
        boolean baseline = Boolean.getBoolean("probe.baseline");
        var level = probe.a;
        boolean remote = probe.mode.contains("remote");
        boolean detach = probe.mode.contains("detach");
        var buyer = remote ? probe.b : level;
        boolean direct = probe.mode.contains("direct");
        boolean opaque = probe.mode.contains("opaque");
        boolean cross = probe.mode.contains("cross");
        var p = new BlockPos(cross ? -16 : -12, 65, 9);
        // A hopper placed directly under an upward-facing packager can pull its own parcel back.
        var storage = opaque ? p.south() : p.below();
        if (tick == 10) {
            level.setChunkForced(-1, 0, true);
            level.setChunkForced(-2, 0, true);
            level.setChunkForced(-16, -15, true);
            level.getChunk(-1, 0);
            level.getChunk(-2, 0);
            level.getChunk(-16, -15);
            if (remote) {
                buyer.setChunkForced(-1, 0, true);
                buyer.getChunk(-1, 0);
            }
        }
        if (tick == 30) {
            if (!opaque && !direct) {
                place(probe, level, storage.west(), "fxntstorage:oak_simple_storage_box");
                if (cross) { place(probe, level, storage.east(), "fxntstorage:oak_simple_storage_box"); }
            }
            place(probe, level, storage, opaque ? "minecraft:hopper[enabled=false]" :
                direct ? "fxntstorage:oak_simple_storage_box" : "fxntstorage:storage_controller");
            place(probe, level, p, opaque ? "create:packager[facing=north]" : "create:packager[facing=up]");
            place(probe, level, p.above(), "create:stock_link[face=floor]");
        }
        if (tick < 60) { return; }
        var sender = (PackagerBlockEntity)level.getBlockEntity(p);
        if (tick == 60) {
            inventory = sender.targetInventory.getInventory();
            check(inventory != null, "no handler");
            var left = new ItemStack(Items.IRON_INGOT, 64);
            for (int i = 0; i < inventory.getSlots() && !left.isEmpty(); i++) { left = inventory.insertItem(i, left, false); }
            var type = Class.forName(CreateOrders.class.getName() + "$Source");
            var method = type.getDeclaredMethod("capture", PackagerBlockEntity.class, ServerLevel.class);
            method.setAccessible(true);
            var inputs = type.getDeclaredMethod("inputs");
            inputs.setAccessible(true);
            var captured = (List<?>)inputs.invoke(method.invoke(null, sender, level));
            System.out.println("FXNT_SOURCE handler=" + inventory.getClass().getName() + " slots=" + inventory.getSlots()
                + " captured=" + captured.size() + " stock=" + stock());
            check(left.isEmpty() && stock() == 64, "stock");
            check(captured.size() == (direct ? 1 : opaque || baseline ? 0 : cross ? 3 : 2), "incomplete input coverage");
        }
        if (tick == 75) {
            var link = (PackagerLinkBlockEntity)level.getBlockEntity(p.above());
            place(probe, buyer, gauge.below(), "minecraft:stone");
            place(probe, buyer, gauge, "create:factory_gauge[face=floor]");
            var board = (FactoryPanelBlockEntity)buyer.getBlockEntity(gauge);
            board.addPanel(PanelSlot.TOP_LEFT, link.behaviour.freqId);
            board.addPanel(PanelSlot.TOP_RIGHT, link.behaviour.freqId);
            output = board.panels.get(PanelSlot.TOP_LEFT);
            var input = board.panels.get(PanelSlot.TOP_RIGHT);
            input.setFilter(new ItemStack(Items.IRON_INGOT));
            output.setFilter(new ItemStack(Items.DIAMOND));
            output.recipeAddress = "fxnt";
            output.count = 1;
            output.upTo = true;
            output.recipeOutput = 1;
            var key = input.getPanelPosition();
            output.targetedBy.put(key, new FactoryPanelConnection(key, 1));
            board.setChanged();
            requestTime = System.nanoTime();
        }
        if (tick >= 75) {
            output = OrderProbe.currentPanel(output);
            level.getChunk(-16, -15).setUnsaved(true);
            if (effects.get() > 0 && firstCommit == 0) {
                firstCommit = tick;
                System.out.println("FXNT_COMMIT ticks=" + (tick - 75) + " ms=" + (System.nanoTime() - requestTime) / 1_000_000);
            }
        }
        if (tick >= 240 && tick % 20 == 0) {
            var rows = probe.records(server);
            check(rows.size() == 1, "one gauge order " + rows.size());
            var row = rows.getFirst();
            var details = row.getCompound("contents");
            int marks = details.getList("witnesses", Tag.TAG_COMPOUND).size();
            String state = row.getString("state");
            if (tick < 720 && (state.equals("packing") || state.equals("checkpoint"))) { return; }
            if (detach) {
                check(level.getBlockEntity(storage) == null, "controller still present");
                var box = level.getBlockEntity(storage.west());
                inventory = (IItemHandler)box.getClass().getMethod("getCapabilityHandler").invoke(box);
            }
            var held = PackageItem.getContents(sender.heldBox).getStackInSlot(0);
            System.out.println("FXNT_END state=" + state + " fallback=" + OrderProbe.fallbackSeen + " marks=" + marks
                + " stock=" + stock() + " packed=" + held + " effects=" + effects + " promises=" + output.getPromised()
                + " reason=" + row.getString("detail"));
            System.out.println("FXNT_IO chunkCalls=" + saves + " flushes=" + flushes + " checkpointMarks=" + witnesses);
            boolean fullScan = opaque || baseline && !direct;
            boolean review = detach || fullScan && probe.mode.contains("drawer-unload");
            check(OrderProbe.fallbackSeen == fullScan, "wrong checkpoint scope");
            check(state.equals(review ? "review" : "packed"), "receipt");
            if (detach) {
                check(row.getString("detail").contains("容器已更换") && flushes.get() == 0, "stale network confirmed");
            } else if (review) {
                check(details.getBoolean("untrackedInputs") && row.getString("detail").contains("[-16, -15]"), "edge control");
            } else if (!fullScan) {
                check(saves.get() == 1 + (cross ? 1 : 0) + (remote ? 1 : 0)
                    && flushes.get() == (remote ? 2 : 1), "witnessed saves");
                check(witnesses.get() == (direct ? 3 : cross ? 5 : 4), "incomplete receipt");
            }
            check(stock() == 63 && held.is(Items.IRON_INGOT) && held.getCount() == 1 && sender.queuedExitingPackages.isEmpty(),
                "conservation");
            check(output.getPromised() == 1 && effects.get() == (review ? 0 : 1), "promise and success callback");
            System.out.println("ORDER_PASS " + probe.mode);
            server.halt(false);
        }
    }

    /** Two disjoint storage networks in the same chunk. Their physical receipts must remain distinct. */
    private void pair(OrderProbe probe, MinecraftServer server, int t) throws Exception {
        var level = probe.a;
        boolean baseline = Boolean.getBoolean("probe.baseline");
        if (t == 10) {
            level.setChunkForced(-1, 0, true);
            level.getChunk(-1, 0);
        }
        if (t != 30 && t != 60 && t != 75 && (t < 240 || t % 20 != 0)) { return; }
        var places = List.of(new BlockPos(-12, 65, 9), new BlockPos(-8, 65, 12));
        if (t >= 240) {
            var rows = probe.records(server);
            long packed = rows.stream().filter(x -> x.getString("state").equals("packed")).count();
            if (t < 800 && packed < 2) { return; }
            System.out.println("FXNT_PAIR t=" + t + " packed=" + packed + " calls=" + saves + " flushes=" + flushes
                + " witnesses=" + witnesses + " effects=" + effects + " fallback=" + OrderProbe.fallbackSeen);
            check(rows.size() == 2 && packed == 2 && effects.get() == 2, "receipt count");
            check(!rows.getFirst().getUUID("id").equals(rows.getLast().getUUID("id")), "duplicate receipt");
            check(OrderProbe.fallbackSeen == baseline && witnesses.get() == (baseline ? 4 : 8), "all witnesses");
            if (!baseline) { check(saves.get() == 1 && flushes.get() == 1, "expected one same-chunk save"); }
        }
        for (int i = 0; i < 2; i++) {
            var pos = places.get(i);
            var boardPos = gauge.south(i);
            if (t == 30) {
                place(probe, level, pos.below().west(), "fxntstorage:oak_simple_storage_box");
                place(probe, level, pos.below(), "fxntstorage:storage_controller");
                place(probe, level, pos, "create:packager[facing=up]");
                place(probe, level, pos.above(), "create:stock_link[face=floor]");
                continue;
            }
            var sender = (PackagerBlockEntity)level.getBlockEntity(pos);
            inventory = sender.targetInventory.getInventory();
            if (t == 60) {
                check(inventory.insertItem(0, new ItemStack(Items.IRON_INGOT, 64), false).isEmpty(), "source init");
            } else if (t == 75) {
                var link = (PackagerLinkBlockEntity)level.getBlockEntity(pos.above());
                place(probe, level, boardPos.below(), "minecraft:stone");
                place(probe, level, boardPos, "create:factory_gauge[face=floor]");
                var board = (FactoryPanelBlockEntity)level.getBlockEntity(boardPos);
                board.addPanel(PanelSlot.TOP_LEFT, link.behaviour.freqId);
                board.addPanel(PanelSlot.TOP_RIGHT, link.behaviour.freqId);
                var panel = paired[i] = board.panels.get(PanelSlot.TOP_LEFT);
                var input = board.panels.get(PanelSlot.TOP_RIGHT);
                input.setFilter(new ItemStack(Items.IRON_INGOT));
                panel.setFilter(new ItemStack(Items.DIAMOND));
                panel.recipeAddress = "paired" + i;
                panel.count = panel.recipeOutput = 1;
                panel.upTo = true;
                var key = input.getPanelPosition();
                panel.targetedBy.put(key, new FactoryPanelConnection(key, 1));
                board.setChanged();
            } else {
                var item = PackageItem.getContents(sender.heldBox).getStackInSlot(0);
                check(stock() == 63 && item.is(Items.IRON_INGOT) && item.getCount() == 1
                        && sender.queuedExitingPackages.isEmpty() && OrderProbe.currentPanel(paired[i]).getPromised() == 1, "stock, output or promise");
            }
        }
        if (t >= 240) {
            System.out.println("ORDER_PASS " + probe.mode);
            server.halt(false);
        }
    }
}
