package probe;

import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlock.PanelSlot;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlockEntity;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class GaugeIsolationProbe {
    private static final BlockPos SOURCE = new BlockPos(8, 87, 6);
    private static final BlockPos SINK = SOURCE.east(4);
    private static final CountDownLatch evaluating = new CountDownLatch(2);
    private static volatile int overlapTick = -1;
    private static volatile ServerLevel delayed;
    private static final java.util.concurrent.atomic.AtomicBoolean firstFlush = new java.util.concurrent.atomic.AtomicBoolean();
    private FactoryPanelBehaviour left, right;
    private boolean enabledRight;
    private int blockedSince;

    public static void evaluate(FactoryPanelBehaviour panel) throws InterruptedException {
        if (overlapTick < 0 || panel.getWorld().getServer().getTickCount() != overlapTick) { return; }
        if (!panel.getPos().equals(SINK.above())) { return; }
        if ("gauge-isolation-coordinated".equals(System.getProperty("probe.mode"))) {
            OrderProbe.check(panel.getClass() != FactoryPanelBehaviour.class, "expected an add-on panel");
            OrderProbe.check(panel.getWorld().getServer().getRunningThread() == Thread.currentThread(),
                "add-on gauge executed outside server thread");
            evaluating.countDown();
            return;
        }
        OrderProbe.check(cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.getCurrentDimension() == panel.getWorld(),
            "local gauge executed outside owner");
        evaluating.countDown();
        OrderProbe.check(evaluating.await(2, TimeUnit.SECONDS), "independent local gauges did not overlap");
    }

    public static boolean pauseFlush() {
        var mode = System.getProperty("probe.mode");
        return ("gauge-isolation-flush".equals(mode) || "gauge-isolation-shared".equals(mode)) && firstFlush.compareAndSet(false, true);
    }

    public static void pauseJournal(net.minecraft.nbt.CompoundTag entry) {
        if ("gauge-isolation-log".equals(System.getProperty("probe.mode")) && delayed != null
                && entry.getString("level").equals(delayed.dimension().location().toString()) && entry.getString("state").equals("packing")) {
            OrderProbe.diskPaused = true;
            OrderProbe.diskGate.join();
        }
    }

    private void place(OrderProbe probe, ServerLevel level, BlockPos pos, String block) {
        probe.handle(level.getServer(), level, "setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " " + block);
    }

    private FactoryPanelBehaviour setup(OrderProbe probe, ServerLevel level, BlockPos source, BlockPos sink, boolean shared) {
        if (!shared) {
            place(probe, level, source.south(), "minecraft:barrel");
            ((net.minecraft.world.Container)level.getBlockEntity(source.south())).setItem(0, new ItemStack(Items.BLUE_ICE, 2));
        }
        place(probe, level, source, shared ? "create:packager[facing=south]" : "create:packager[facing=north]");
        place(probe, level, sink.south(), "minecraft:barrel");
        place(probe, level, sink, "create:packager[facing=north]");
        place(probe, level, source.above(), "create:stock_link[face=floor]");
        var link = (PackagerLinkBlockEntity)level.getBlockEntity(source.above());
        place(probe, level, sink.above(), "create:factory_gauge[face=floor]");
        var board = (FactoryPanelBlockEntity)level.getBlockEntity(sink.above());
        board.addPanel(PanelSlot.TOP_LEFT, link.behaviour.freqId);
        board.restocker = true;
        var panel = board.panels.get(PanelSlot.TOP_LEFT);
        panel.setFilter(new ItemStack(Items.BLUE_ICE));
        panel.recipeAddress = "isolation";
        panel.upTo = true;
        panel.count = 0;
        board.setChanged();
        return panel;
    }

    private int shipped(ServerLevel level, BlockPos pos) {
        var sender = (PackagerBlockEntity)level.getBlockEntity(pos);
        var contents = com.simibubi.create.content.logistics.box.PackageItem.getContents(sender.heldBox);
        return contents.getStackInSlot(0).getCount();
    }

    void tick(OrderProbe probe, MinecraftServer server, int tick) throws Exception {
        boolean shared = probe.mode.endsWith("shared");
        var other = shared ? probe.a : probe.b;
        var sourceB = shared ? SOURCE.south(2) : SOURCE;
        if (tick == 30) {
            delayed = probe.a;
            left = setup(probe, probe.a, SOURCE, SINK, false);
            right = setup(probe, other, sourceB, shared ? SINK.south(3) : SINK, shared);
            OrderProbe.check(!left.network.equals(right.network), "separate logistics networks");
        }
        if (tick < 55) { return; }
        left = OrderProbe.currentPanel(left);
        right = OrderProbe.currentPanel(right);
        boolean overlap = probe.mode.endsWith("parallel") || probe.mode.endsWith("coordinated");
        if (tick == 55) {
            left.count = 1;
            left.panelBE().setChanged();
            if (overlap) {
                right.count = 1;
                right.panelBE().setChanged();
                overlapTick = 60;
            }
        }
        if (!overlap && OrderProbe.diskPaused && !enabledRight) {
            right.count = 1;
            right.panelBE().setChanged();
            enabledRight = true;
            blockedSince = tick;
        }
        if (tick % 10 == 0) {
            var rows = probe.records(server);
            boolean completedB = rows.stream().anyMatch(r -> r.getUUID("network").equals(right.network)
                && r.getString("state").equals("packed"));
            if (shared && enabledRight && !OrderProbe.diskGate.isDone() && tick - blockedSince >= 90) {
                OrderProbe.check(rows.stream().anyMatch(r -> r.getUUID("network").equals(right.network)), "second gauge requested shared barrel");
                OrderProbe.check(!completedB && shipped(other, sourceB) == 0
                    && ((net.minecraft.world.Container)other.getBlockEntity(SOURCE.south())).countItem(Items.BLUE_ICE) == 1,
                    "shared barrel was reserved through verification");
                OrderProbe.diskGate.complete(null);
            }
            if (!shared && completedB && !OrderProbe.diskGate.isDone()) {
                OrderProbe.check(shipped(other, sourceB) == 1, "independent supplier produced exactly one item");
                if (!overlap) {
                    OrderProbe.check(enabledRight && rows.stream().noneMatch(r -> r.getString("level").equals(
                        probe.a.dimension().location().toString()) && r.getString("state").equals("packed")), "first order still delayed");
                }
                OrderProbe.diskGate.complete(null);
            }
            if (rows.size() == 2 && rows.stream().allMatch(r -> r.getString("state").equals("packed"))) {
                OrderProbe.check(shipped(probe.a, SOURCE) == 1 && shipped(other, sourceB) == 1, "both actual parcels");
                OrderProbe.check(((net.minecraft.world.Container)probe.a.getBlockEntity(SOURCE.south())).countItem(Items.BLUE_ICE)
                    == (shared ? 0 : 1), "physical source conserved");
                if (overlap) { OrderProbe.check(evaluating.getCount() == 0, "both local gauges evaluated"); }
                System.out.println("ORDER_PASS " + probe.mode);
                server.halt(false);
            }
        }
        if (tick >= 390) {
            OrderProbe.diskGate.complete(null);
            throw new AssertionError("unrelated gauge failed to complete while first shipment delayed");
        }
    }
}
