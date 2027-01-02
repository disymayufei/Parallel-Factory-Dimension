package cn.disy920.dimparallel_factory.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/** 已加载的 Create 物流端点。两个维度的工作线程可能同时报告网络变更。 */
public final class CreateLogisticsRoutes<L> {
    public static final CreateLogisticsRoutes<ServerLevel> LOADED = new CreateLogisticsRoutes<>();
    private record Endpoint<L>(L level, UUID network, boolean supplier) {}
    private final Map<Object, Endpoint<L>> endpoints = new IdentityHashMap<>();
    private Map<L, Set<L>> remoteSources = Map.of();
    private Map<UUID, List<Object>> supplierLinks = Map.of();
    private Map<UUID, Set<L>> supplierLevels = Map.of();
    private boolean changed;

    public synchronized void update(Object token, L level, @Nullable UUID network, boolean supplier) {
        if (network == null) {
            remove(token);
            return;
        }
        var previous = endpoints.get(token);
        if (previous != null && previous.level().equals(level) && previous.network().equals(network)
            && previous.supplier() == supplier) {
            return;
        }
        endpoints.put(token, new Endpoint<>(level, network, supplier));
        changed = true;
    }

    public synchronized boolean contains(Object token) { return endpoints.containsKey(token); }

    public synchronized void remove(Object token) {
        if (endpoints.remove(token) != null) {
            changed = true;
        }
    }

    public synchronized void unload(L level) {
        if (endpoints.values().removeIf(endpoint -> endpoint.level().equals(level))) {
            changed = true;
        }
    }

    public synchronized void clear() {
        endpoints.clear();
        remoteSources = Map.of();
        supplierLinks = Map.of();
        supplierLevels = Map.of();
        changed = false;
    }

    /** 同一刻只使用一份快照，避免中途改频使维度被重复调度或漏掉。 */
    public synchronized Map<L, Set<L>> remoteSources() {
        rebuildIfChanged();
        return remoteSources;
    }

    public synchronized List<Object> suppliers(UUID network) {
        rebuildIfChanged();
        return supplierLinks.getOrDefault(network, List.of());
    }

    /** Never hold the route monitor while waiting for a level that may be publishing a new link. */
    public synchronized Set<L> supplierLevels(UUID network) {
        rebuildIfChanged();
        return supplierLevels.getOrDefault(network, Set.of());
    }

    private void rebuildIfChanged() {
        if (!changed) {
            return;
        }
        Map<UUID, Set<L>> suppliers = new HashMap<>();
        Map<UUID, List<Object>> links = new HashMap<>();
        endpoints.forEach((token, endpoint) -> {
            if (endpoint.supplier()) {
                suppliers.computeIfAbsent(endpoint.network(), id -> new HashSet<>()).add(endpoint.level());
                links.computeIfAbsent(endpoint.network(), id -> new ArrayList<>()).add(token);
            }
        });
        Map<L, Set<L>> result = new HashMap<>();
        for (var endpoint : endpoints.values()) {
            if (endpoint.supplier()) {
                continue;
            }
            var sources = suppliers.get(endpoint.network());
            if (sources != null) {
                for (L source : sources) {
                    if (!endpoint.level().equals(source)) {
                        result.computeIfAbsent(endpoint.level(), level -> new HashSet<>()).add(source);
                    }
                }
            }
        }
        result.replaceAll((reader, sources) -> Set.copyOf(sources));
        remoteSources = Map.copyOf(result);
        links.replaceAll((network, tokens) -> List.copyOf(tokens));
        supplierLinks = Map.copyOf(links);
        suppliers.replaceAll((network, levels) -> Set.copyOf(levels));
        supplierLevels = Map.copyOf(suppliers);
        changed = false;
    }
}
