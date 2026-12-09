package cn.disy920.dimparallel_factory.logistics;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.Multimap;
import com.simibubi.create.content.logistics.packager.IdentifiedInventory;
import com.simibubi.create.content.logistics.packager.InventorySummary;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.packager.PackagingRequest;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour;
import com.simibubi.create.content.logistics.packagerLink.LogisticsManager;
import com.simibubi.create.content.logistics.stockTicker.PackageOrderWithCrafts;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;

/** The coordinator keeps Create's order number, package sequence and shared last-package flags intact. */
final class CreatePacking {
    private CreatePacking() {}

    static ServerLevel soleSupplier(UUID network) {
        ServerLevel owner = null;
        for (var link : LogisticallyLinkedBehaviour.getAllPresent(network, true)) {
            if (!(link.getWorld() instanceof ServerLevel level) || (owner != null && owner != level)) {
                return null;
            }
            owner = level;
        }
        return owner;
    }

    static Multimap<PackagerBlockEntity, PackagingRequest> plan(UUID network, PackageOrderWithCrafts order,
            IdentifiedInventory excluded, String address) {
        if (DimensionTickCoordinator.isParallelThread()) {
            // The coordinator has already checked all ingredient networks before dispatching a local panel.
            return LogisticsManager.findPackagersForRequest(network, order, excluded, address);
        }
        ServerLevel owner = soleSupplier(network);
        if (owner == null) {
            return LogisticsManager.findPackagersForRequest(network, order, excluded, address);
        }
        return DimensionTickCoordinator.onIdleLevel(owner,
            () -> LogisticsManager.findPackagersForRequest(network, order, excluded, address));
    }

    static InventorySummary perform(Multimap<PackagerBlockEntity, PackagingRequest> plan) {
        Map<ServerLevel, Multimap<PackagerBlockEntity, PackagingRequest>> byLevel = new LinkedHashMap<>();
        for (var entry : plan.asMap().entrySet()) {
            var owner = (ServerLevel)entry.getKey().getLevel();
            byLevel.computeIfAbsent(owner, ignored -> ArrayListMultimap.create()).putAll(entry.getKey(), entry.getValue());
        }
        var actual = new InventorySummary();
        byLevel.forEach((level, part) -> actual.add(DimensionTickCoordinator.onIdleLevel(level, () -> pack(part))));
        return actual;
    }

    static InventorySummary pack(Multimap<PackagerBlockEntity, PackagingRequest> part) {
        var before = new HashMap<PackagerBlockEntity, CreateOrders.Output>();
        part.asMap().forEach((packager, requests) -> before.put(packager, new CreateOrders.Output(packager, requests)));
        LogisticsManager.performPackageRequests(part);
        var actual = new InventorySummary();
        before.forEach((packager, output) -> {
            output.countNew(packager, actual);
            packager.setChanged();
        });
        return actual;
    }
}
