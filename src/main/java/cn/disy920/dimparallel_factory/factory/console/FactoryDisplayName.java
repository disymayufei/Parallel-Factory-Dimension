package cn.disy920.dimparallel_factory.factory.console;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;

/** 玩家名称只用于显示，工厂归属始终按 UUID 判断。 */
public final class FactoryDisplayName {
    private FactoryDisplayName() {}

    public static String forOwner(MinecraftServer server, UUID owner) {
        return PublicFactory.OWNER.equals(owner) ? PublicFactory.NAME : describe(playerName(server, owner));
    }

    public static String playerName(MinecraftServer server, UUID owner) {
        if (PublicFactory.OWNER.equals(owner)) {
            return "服务器";
        }
        var online = server.getPlayerList().getPlayer(owner);
        if (online != null) {
            return online.getGameProfile().getName();
        }
        var known = net.neoforged.neoforge.common.UsernameCache.getLastKnownUsername(owner);
        if (known != null) {
            return known;
        }
        var cache = server.getProfileCache();
        return cache == null ? owner.toString() : cache.get(owner).map(profile -> profile.getName()).orElse(owner.toString());
    }

    public static String suffixOrDefault(String suffix) { return suffix.isEmpty() ? "工厂维度" : suffix; }

    public static String stripOwnerPrefix(String ownerName, String input) {
        String prefix = ownerName + "的";
        String suffix = input.strip();
        while (suffix.startsWith(prefix)) suffix = suffix.substring(prefix.length()).stripLeading();
        return suffix;
    }

    static String describe(String name) {
        return name == null || name.isBlank() ? "该玩家的工厂维度" : name + "的工厂维度";
    }
}
