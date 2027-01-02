package cn.disy920.dimparallel_factory.core;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/** One publication for both views. This snapshots membership, never the mutable players themselves. */
public record PlayerRoster(List<ServerPlayer> players, Map<UUID, ServerPlayer> byId) {
    public static PlayerRoster copyOf(List<ServerPlayer> online) {
        var byId = HashMap.<UUID, ServerPlayer>newHashMap(online.size());
        for (var player : online) {
            byId.put(player.getUUID(), player);
        }
        return new PlayerRoster(List.copyOf(online), Collections.unmodifiableMap(byId));
    }
}
