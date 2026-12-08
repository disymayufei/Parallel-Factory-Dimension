package cn.disy920.dimparallel_factory.logistics;

import com.google.common.collect.Multimap;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.packager.*;
import com.simibubi.create.content.logistics.packagerLink.LogisticsManager;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour.RequestType;
import com.simibubi.create.content.logistics.stockTicker.PackageOrderWithCrafts;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

/** One panel evaluates all ingredient networks against live inventories after the workers join. */
public final class GaugeOrders {
    private static final ConcurrentLinkedQueue<FactoryPanelBehaviour> deferred = new ConcurrentLinkedQueue<>();
    private static final ThreadLocal<Boolean> runningDeferred = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<GaugeOrders> current = new ThreadLocal<>();
    private final FactoryPanelBehaviour panel;
    private final List<Multimap<PackagerBlockEntity, PackagingRequest>> plans = new ArrayList<>();
    private final ListTag inputs = new ListTag();
    private final InventorySummary requested = new InventorySummary();
    private final InventorySummary actual = new InventorySummary();
    private boolean completePlan = true;
    private UUID id;
    private final List<Runnable> successEffects = new ArrayList<>();
    private static final Map<UUID, List<Runnable>> afterCommit = new HashMap<>();

    public void successEffect(Runnable effect) { successEffects.add(effect); }

    static void completed(UUID id, String state) {
        var effects = afterCommit.remove(id);
        if (effects != null && (state.equals("packed") || state.equals("partial"))) {
            effects.forEach(Runnable::run);
        }
    }
    private boolean performed;
    private boolean full;
    private boolean restock;
    private final Set<PackagerBlockEntity> suppliers = new HashSet<>();

    private GaugeOrders(FactoryPanelBehaviour panel) { this.panel = panel; }
    public static GaugeOrders current() { return current.get(); }
    public static boolean shouldDefer() { return !runningDeferred.get(); }
    public static void defer(FactoryPanelBehaviour panel) {
        if (CreateOrders.processing()) { deferred.add(panel); }
    }
    static void clear() { deferred.clear(); afterCommit.clear(); current.remove(); }

    static void runDeferred() {
        runningDeferred.set(true);
        try { drain(); }
        finally { runningDeferred.remove(); }
    }

    private static void drain() {
        FactoryPanelBehaviour panel;
        while ((panel = deferred.poll()) != null) {
            var be = panel.panelBE();
            if (!be.isRemoved() && be.getLevel() instanceof ServerLevel l && l.hasChunkAt(be.getBlockPos())
                    && l.getBlockEntity(be.getBlockPos()) == be) { panel.tick(); }
        }
    }

    public static void run(FactoryPanelBehaviour panel, Runnable tickRequests) {
        var tx = new GaugeOrders(panel);
        if (CreateOrders.blockedGauge(tx.key())) { return; }
        current.set(tx);
        try {
            tickRequests.run();
            tx.finish();
        } catch (IOException | RuntimeException failure) {
            CreateOrders.suspend(failure);
        } finally {
            current.remove();
        }
    }

    private String key() {
        return panel.getWorld().dimension().location() + "/" + panel.getPos().asLong() + "/" + panel.slot.name() + "/" + panel.network;
    }

    public Multimap<PackagerBlockEntity, PackagingRequest> plan(UUID network, PackageOrderWithCrafts order,
            IdentifiedInventory excluded, String address) {
        var input = new CompoundTag();
        input.putUUID("network", network);
        input.putString("address", address);
        var ops = panel.getWorld().registryAccess().createSerializationContext(NbtOps.INSTANCE);
        input.put("order", PackageOrderWithCrafts.CODEC.encodeStart(ops, order).getOrThrow());
        inputs.add(input);
        var need = new InventorySummary();
        need.addAllBigItemStacks(order.stacks());
        requested.add(need);
        var plan = LogisticsManager.findPackagersForRequest(network, order, excluded, address);
        var offered = new InventorySummary();
        plan.values().forEach(r -> offered.add(r.item(), r.getCount()));
        completePlan &= !plan.isEmpty() && need.getStacks().stream().allMatch(r -> offered.getCountOf(r.stack) >= r.count);
        plans.add(plan);
        return plan;
    }

    public void perform() {
        if (performed) { return; }
        performed = true;
        if (!completePlan) { return; }
        var data = new CompoundTag();
        data.putString("gauge", key());
        data.putString("level", panel.getWorld().dimension().location().toString());
        data.putLong("pos", panel.getPos().asLong());
        data.putString("address", panel.recipeAddress);
        data.putUUID("network", panel.network);
        data.put("inputs", inputs);
        id = CreateOrders.beginGauge(((ServerLevel)panel.getWorld()).getServer(), data);
        if (id == null) { return; }
        for (var plan : plans) {
            Map<PackagerBlockEntity, CreateOrders.Output> before = new HashMap<>();
            plan.keySet().forEach(p -> before.put(p, new CreateOrders.Output(p, plan.get(p))));
            LogisticsManager.performPackageRequests(plan);
            before.forEach((p, old) -> {
                old.countNew(p, actual);
                p.setChanged();
                suppliers.add(p);
            });
        }
        full = requested.getStacks().stream().allMatch(r -> actual.getCountOf(r.stack) == r.count);
        for (var input : inputs) {
            var network = ((CompoundTag)input).getUUID("network");
            LogisticsManager.SUMMARIES.invalidate(network);
            LogisticsManager.ACCURATE_SUMMARIES.invalidate(network);
        }
    }

    public boolean full() { return full; }
    public boolean restock(UUID network, PackageOrderWithCrafts order, IdentifiedInventory excluded, String address) {
        restock = true;
        var plan = plan(network, order, excluded, address);
        if (plan.keySet().stream().anyMatch(p -> p.isTooBusyFor(RequestType.RESTOCK))) { return false; }
        perform();
        return !actual.isEmpty();
    }

    public int packed(net.minecraft.world.item.ItemStack item) { return actual.getCountOf(item); }

    private void finish() throws IOException {
        if (id == null) { return; }
        var level = (ServerLevel)panel.getWorld();
        if (!full && (!restock || actual.isEmpty())) {
            CreateOrders.gaugeReview(level.getServer(), id, actual);
            return;
        }
        // Persist the promise and output together before releasing this panel to issue another order.
        panel.panelBE().setChanged();
        afterCommit.put(id, successEffects);
        CreateOrders.gaugePacked(level.getServer(), id, suppliers, full, actual);
    }
}
