package cn.disy920.dimparallel_factory.logistics;

import com.google.common.collect.Multimap;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.packager.*;
import com.simibubi.create.content.logistics.packagerLink.LogisticsManager;
import com.simibubi.create.content.logistics.packagerLink.RequestPromiseQueue;
import com.simibubi.create.content.logistics.packagerLink.RequestPromise;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour.RequestType;
import com.simibubi.create.content.logistics.stockTicker.PackageOrderWithCrafts;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;

/** One panel evaluates all ingredient networks against live inventories after the workers join. */
public final class GaugeOrders {
    private static final ConcurrentLinkedQueue<FactoryPanelBehaviour> deferred = new ConcurrentLinkedQueue<>();
    private static final ThreadLocal<Boolean> runningDeferred = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<GaugeOrders> current = new ThreadLocal<>();
    private static final ThreadLocal<List<GaugeOrders>> localPlans = new ThreadLocal<>();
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
    private boolean awaitingSupplier;
    private IdentifiedInventory excludedInput;
    private RequestPromiseQueue promiseQueue;
    private RequestPromise promise;
    private final Set<PackagerBlockEntity> suppliers = new HashSet<>();

    private GaugeOrders(FactoryPanelBehaviour panel) { this.panel = panel; }
    public static GaugeOrders current() { return current.get(); }
    public static boolean shouldDefer() { return !runningDeferred.get(); }
    public static boolean evaluatingLocally() { return localPlans.get() != null; }
    public static void defer(FactoryPanelBehaviour panel) {
        if (CreateOrders.processing()) {
            IndependentFactories.publishForPost(() -> deferred.add(panel));
        }
    }
    static void clear() { deferred.clear(); afterCommit.clear(); current.remove(); }

    static void runDeferred() {
        var origins = new HashMap<UUID, Optional<ServerLevel>>();
        var batches = new LinkedHashMap<ServerLevel, List<FactoryPanelBehaviour>>();
        FactoryPanelBehaviour panel;
        while ((panel = deferred.poll()) != null) {
            if (!(panel.getWorld() instanceof ServerLevel level)) { continue; }
            var owner = local(panel, level, origins) ? level : null;
            batches.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(panel);
        }
        var coordinated = batches.remove(null);
        var futures = new ArrayList<java.util.concurrent.CompletableFuture<List<GaugeOrders>>>();
        try {
            batches.forEach((owner, batch) -> futures.add(DimensionTickCoordinator.submitIdleLevel(owner, () -> {
                var evaluated = new ArrayList<GaugeOrders>();
                localPlans.set(evaluated);
                try {
                    drain(batch);
                    return evaluated;
                } finally {
                    localPlans.remove();
                }
            })));
        } finally {
            IndependentFactories.await(java.util.concurrent.CompletableFuture.allOf(futures.toArray(java.util.concurrent.CompletableFuture[]::new)));
            batches.keySet().forEach(IndependentFactories::acquire);
        }
        PackingInbox.applyReceipts();
        for (var future : futures) {
            for (var tx : future.join()) { tx.commitLocalPlan(); }
        }
        if (coordinated != null) { drain(coordinated); }
    }

    private static boolean local(FactoryPanelBehaviour panel, ServerLevel level, Map<UUID, Optional<ServerLevel>> origins) {
        if (!DimensionTickCoordinator.usesIdleWorker(level) || panel.getClass() != FactoryPanelBehaviour.class) {
            return false;
        }
        if (!ownsNetwork(level, panel.network, origins)) { return false; }
        for (var pos : panel.targetedBy.keySet()) {
            if (!level.hasChunkAt(pos.pos())) { return false; }
            var input = FactoryPanelBehaviour.at(level, pos);
            if (input == null || input.getClass() != FactoryPanelBehaviour.class || !ownsNetwork(level, input.network, origins)) { return false; }
        }
        return true;
    }

    private static boolean ownsNetwork(ServerLevel level, UUID network, Map<UUID, Optional<ServerLevel>> origins) {
        return network != null && origins.computeIfAbsent(network, id -> Optional.ofNullable(CreatePacking.soleSupplier(id))).orElse(null) == level;
    }

    private static void drain(List<FactoryPanelBehaviour> batch) {
        runningDeferred.set(true);
        try {
            for (var panel : batch) {
                var be = panel.panelBE();
                if (panel.active && !be.isRemoved() && be.getLevel() instanceof ServerLevel l && l.hasChunkAt(be.getBlockPos())
                        && l.getBlockEntity(be.getBlockPos()) == be) { panel.tick(); }
            }
        }
        finally { runningDeferred.remove(); }
    }

    public static void run(FactoryPanelBehaviour panel, Runnable tickRequests) {
        var tx = new GaugeOrders(panel);
        if (CreateOrders.blockedGauge(tx.key())) { return; }
        current.set(tx);
        try {
            tickRequests.run();
            tx.finish();
        } catch (RuntimeException failure) {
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
        excludedInput = excluded;
        var need = new InventorySummary();
        need.addAllBigItemStacks(order.stacks());
        requested.add(need);
        var plan = CreatePacking.plan(network, order, excluded, address);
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
        if (localPlans.get() != null) {
            // Capture vanilla's prospective promise and effects. Only the coordinator admits a withdrawal.
            awaitingSupplier = true;
            localPlans.get().add(this);
            return;
        }
        dispatch();
    }

    private void commitLocalPlan() {
        if (!CreateOrders.processing()) { return; }
        awaitingSupplier = false;
        dispatch();
        if (id == null || awaitingSupplier) { return; }
        applyPromise();
        finish();
    }

    private void dispatch() {
        var data = new CompoundTag();
        data.putString("gauge", key());
        data.putString("level", panel.getWorld().dimension().location().toString());
        data.putLong("pos", panel.getPos().asLong());
        data.putString("address", panel.recipeAddress);
        data.putUUID("network", panel.network);
        data.put("inputs", inputs);
        var plannedSuppliers = new HashSet<PackagerBlockEntity>();
        for (var plan : plans) { plannedSuppliers.addAll(plan.keySet()); }
        id = CreateOrders.beginGauge((ServerLevel)panel.getWorld(), panel.getPos(), data, plannedSuppliers);
        if (id == null) { return; }
        if (plans.size() == 1) {
            var plan = plans.getFirst();
            var network = inputs.getCompound(0).getUUID("network");
            var level = (ServerLevel)panel.getWorld();
            awaitingSupplier = PackingInbox.offer(network, plan, excludedInput, RequestType.RESTOCK,
                result -> received(level, data, plan, result));
            if (awaitingSupplier) { return; }
        }
        for (var plan : plans) {
            actual.add(CreatePacking.perform(plan));
            suppliers.addAll(plan.keySet());
        }
        full = requested.getStacks().stream().allMatch(r -> actual.getCountOf(r.stack) == r.count);
        for (var input : inputs) {
            var network = ((CompoundTag)input).getUUID("network");
            LogisticsManager.SUMMARIES.invalidate(network);
            LogisticsManager.ACCURATE_SUMMARIES.invalidate(network);
        }
    }

    public boolean full() { return awaitingSupplier || full; }
    public boolean restock(UUID network, PackageOrderWithCrafts order, IdentifiedInventory excluded, String address) {
        restock = true;
        var plan = plan(network, order, excluded, address);
        if (plan.keySet().stream().anyMatch(p -> p.isTooBusyFor(RequestType.RESTOCK))) { return false; }
        perform();
        return awaitingSupplier || !actual.isEmpty();
    }

    public void promise(RequestPromiseQueue queue, RequestPromise next) {
        if (awaitingSupplier) {
            promiseQueue = queue;
            promise = next;
        } else {
            if (restock) { next.promisedStack.count = actual.getCountOf(next.promisedStack.stack); }
            queue.add(next);
        }
    }

    private void received(ServerLevel level, CompoundTag request, Multimap<PackagerBlockEntity, PackagingRequest> plan, PackingInbox.Result result) {
        awaitingSupplier = false;
        var server = level.getServer();
        if (!result.attempted()) {
            CreateOrders.finish(server, id, "closed", "供货端已改变，未扣货", null);
            return;
        }
        actual.add(result.counts());
        full = requested.getStacks().stream().allMatch(r -> actual.getCountOf(r.stack) == r.count);
        suppliers.addAll(plan.keySet());
        var network = inputs.getCompound(0).getUUID("network");
        LogisticsManager.SUMMARIES.invalidate(network);
        LogisticsManager.ACCURATE_SUMMARIES.invalidate(network);
        var be = panel.panelBE();
        if (result.error() != null || !panel.active || be.isRemoved() || server.getLevel(level.dimension()) != level
                || !level.hasChunkAt(be.getBlockPos()) || level.getBlockEntity(be.getBlockPos()) != be
                || be.panels.get(panel.slot) != panel || !request.getString("gauge").equals(key())
                || !panel.recipeAddress.equals(request.getString("address")) || (promise != null &&
                    !net.minecraft.world.item.ItemStack.isSameItemSameComponents(promise.promisedStack.stack, panel.getFilter()))) {
            CreateOrders.gaugeReview(server, id, actual);
            return;
        }
        applyPromise();
        finish();
    }

    private void applyPromise() {
        if (promise != null && (full || restock && !actual.isEmpty())) {
            if (restock) { promise.promisedStack.count = actual.getCountOf(promise.promisedStack.stack); }
            promiseQueue.add(promise);
        }
    }

    private void finish() {
        if (id == null || awaitingSupplier) { return; }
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
