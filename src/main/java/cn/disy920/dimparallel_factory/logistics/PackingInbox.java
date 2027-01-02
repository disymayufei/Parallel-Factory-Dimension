package cn.disy920.dimparallel_factory.logistics;

import cn.disy920.dimparallel_factory.factory.performance.FactoryHeatControl;
import com.google.common.collect.Multimap;
import com.simibubi.create.content.logistics.packager.IdentifiedInventory;
import com.simibubi.create.content.logistics.packager.InventorySummary;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.packager.PackagingRequest;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour.RequestType;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;

/** The server publishes jobs between ticks. Only the owning level consumes its FIFO during a level tick. */
public final class PackingInbox {
    record Result(InventorySummary counts, boolean attempted, RuntimeException error) {}
    private record Job(UUID network, PackagerLinkBlockEntity link, PackagerBlockEntity packager,
            Multimap<PackagerBlockEntity, PackagingRequest> plan, IdentifiedInventory excluded, RequestType type,
            CreateOrders.Source source, Consumer<Result> reply) {}
    private static final Map<ServerLevel, ConcurrentLinkedQueue<Job>> queues = new ConcurrentHashMap<>();
    private static final ConcurrentLinkedQueue<Runnable> receipts = new ConcurrentLinkedQueue<>();
    private static final ThreadLocal<Boolean> draining = new ThreadLocal<>();

    private PackingInbox() {}

    static boolean offer(UUID network, Multimap<PackagerBlockEntity, PackagingRequest> plan,
            IdentifiedInventory excluded, RequestType type, Consumer<Result> reply) {
        // A single request has no cross-machine partial commit. Mixed recipes keep the same-tick commit window.
        if (plan.keySet().size() != 1) { return false; }
        var p = plan.keySet().iterator().next();
        if (p.getClass() != PackagerBlockEntity.class || !(p.getLevel() instanceof ServerLevel level)) { return false; }
        for (var behaviour : LogisticallyLinkedBehaviour.getAllPresent(network, true)) {
            if (behaviour.blockEntity instanceof PackagerLinkBlockEntity link && link.getLevel() == level && link.getPackager() == p) {
                var source = CreateOrders.reservedSource(p);
                queues.computeIfAbsent(level, key -> new ConcurrentLinkedQueue<>()).add(new Job(network, link, p, plan, excluded, type, source, reply));
                return true;
            }
        }
        return false;
    }

    public static boolean draining() { return Boolean.TRUE.equals(draining.get()); }
    public static void publishArrivals(Runnable work) {
        IndependentFactories.publishForPost(() -> receipts.add(work));
    }

    static void drain(ServerLevel level) {
        var queue = queues.get(level);
        if (queue == null || queue.isEmpty()) { return; }
        draining.set(true);
        try {
            // Admission has already reserved each supplier before publishing its job.
            while (!queue.isEmpty()) {
                var job = queue.remove();
                Result result;
                try {
                    result = process(level, job);
                } catch (RuntimeException error) {
                    result = new Result(new InventorySummary(), true, error);
                }
                complete(job, result);
            }
        } finally {
            draining.remove();
        }
    }

    private static Result process(ServerLevel level, Job job) {
        var p = job.packager;
        var link = job.link;
        if (!CreateOrders.processing() || FactoryHeatControl.blocksFreight(level) || !level.hasChunkAt(link.getBlockPos())
                || !level.hasChunkAt(p.getBlockPos()) || level.getBlockEntity(link.getBlockPos()) != link
                || level.getBlockEntity(p.getBlockPos()) != p || !job.network.equals(link.behaviour.freqId)
                || link.behaviour.redstonePower == 15 || link.getPackager() != p || p.isTooBusyFor(job.type)
                || !job.source.matches(p) || (job.excluded != null && p.isTargetingSameInventory(job.excluded))) {
            return new Result(new InventorySummary(), false, null);
        }
        var needed = new InventorySummary();
        job.plan.values().forEach(request -> needed.add(request.item(), request.getCount()));
        var supply = p.getAvailableItems();
        for (var item : needed.getStacks()) {
            if (supply.getCountOf(item.stack) < item.count) {
                return new Result(new InventorySummary(), false, null);
            }
        }
        return new Result(CreatePacking.pack(job.plan), true, null);
    }

    private static void complete(Job job, Result result) {
        publishArrivals(() -> job.reply.accept(result));
    }

    static void collect() {
        // A background supplier may have crossed a server tick, or be waiting for its next local tick.
        queues.entrySet().removeIf(entry -> {
            var level = entry.getKey();
            if (IndependentFactories.busy(level)) {
                return false;
            }
            var queue = entry.getValue();
            if (!queue.isEmpty() && IndependentFactories.enabled()
                    && level.getServer().getLevel(level.dimension()) == level && !FactoryHeatControl.blocksFreight(level)) {
                return false;
            }
            while (!queue.isEmpty()) {
                complete(queue.remove(), new Result(new InventorySummary(), false, null));
            }
            return true;
        });
        applyReceipts();
    }

    static void applyReceipts() {
        Runnable next;
        while ((next = receipts.poll()) != null) { next.run(); }
    }

    static void clear() {
        queues.clear();
        receipts.clear();
    }
}
