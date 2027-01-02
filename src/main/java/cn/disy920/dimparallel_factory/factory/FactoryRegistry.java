package cn.disy920.dimparallel_factory.factory;

import cn.disy920.dimparallel_factory.factory.permission.FactoryPermissions;
import cn.disy920.dimparallel_factory.factory.vein.FactoryVein;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/** 在内存中以线程安全的方式保存工厂归属和明确授权，由 FactoryService 写入存档。 */
public final class FactoryRegistry {
    public enum PermissionSource { OWNER, EXPLICIT, GROUP, MEMBER, PUBLIC, DEFAULT }
    public record PermissionDecision(boolean allowed, PermissionSource source) {}
    private final Map<UUID, String> destinations = new HashMap<>();
    synchronized @Nullable String destination(UUID player) { return destinations.get(player); }

    synchronized void setDestination(UUID player, String dimension) { destinations.put(player, dimension); }
    private final Map<String, Factory> factories = new HashMap<>();
    public static final int MAX_FACTORIES = 3;
    private final Map<UUID, java.util.SortedMap<Integer, String>> owned = new HashMap<>();

    public synchronized void register(String dimension, UUID owner) {
        registerSlot(dimension, owner, 1);
    }

    private void registerSlot(String dimension, UUID owner, int slot) {
        if (PublicFactory.ID.equals(dimension) != PublicFactory.OWNER.equals(owner)
                || (PublicFactory.OWNER.equals(owner) && slot != 1)) {
            throw new IllegalArgumentException("公共工厂使用保留的维度和所有者。");
        }
        Objects.requireNonNull(dimension);
        Objects.requireNonNull(owner);
        if (dimension.isBlank() || factories.containsKey(dimension) || slot < 1 || slot > MAX_FACTORIES) {
            throw new IllegalStateException("Invalid or occupied factory slot");
        }
        var slots = owned.computeIfAbsent(owner, ignored -> new java.util.TreeMap<>());
        if (slots.putIfAbsent(slot, dimension) != null) {
            throw new IllegalStateException("Factory slot already occupied");
        }
        factories.put(dimension, new Factory(owner, slot));
    }

    public synchronized Optional<String> ownedBy(UUID player) {
        var slots = owned.get(player);
        return slots == null ? Optional.empty() : Optional.ofNullable(slots.get(1));
    }

    public synchronized java.util.List<String> ownedFactories(UUID owner) {
        var slots = owned.get(owner);
        return slots == null ? java.util.List.of() : java.util.List.copyOf(slots.values());
    }

    public synchronized int slot(String id) { return requireFactory(id).slot; }

    synchronized void unlock(String id, String source) {
        var owner = requireFactory(source).owner;
        addOwned(id, owner);
        requireFactory(id).noticeFrom = source;
    }

    synchronized void addOwned(String id, UUID owner) {
        int next = ownedFactories(owner).size() + 1;
        registerSlot(id, owner, next);
        if (next > 1) {
            requireFactory(id).suffix = "工厂维度" + next;
        }
    }

    synchronized String noticeFrom(String id) { return requireFactory(id).noticeFrom; }

    synchronized void clearNotice(String id) { requireFactory(id).noticeFrom = ""; }

    public synchronized Optional<UUID> ownerOf(String dimension) {
        Factory factory = factories.get(dimension);
        return factory == null ? Optional.empty() : Optional.of(factory.owner);
    }

    public synchronized Set<String> dimensions() { return Set.copyOf(factories.keySet()); }

    public synchronized String suffix(String dimension) { return requireFactory(dimension).suffix; }

    synchronized Map<Integer, FactoryVein> veins(String dimension) { return requireFactory(dimension).veins; }

    synchronized void placeVein(String dimension, UUID actor, int cell, FactoryVein kind) {
        var factory = managed(dimension, actor);
        if (cell < 0 || cell >= 256) {
            throw new IllegalArgumentException("区块超出工厂边界");
        }
        if (factory.veins.containsKey(cell)) {
            throw new IllegalArgumentException("该区块已有矿脉");
        }
        if (FactoryVein.remaining(factory.veins) < kind.cost) {
            throw new IllegalArgumentException("该工厂的点数不足");
        }
        var next = new HashMap<>(factory.veins);
        next.put(cell, kind);
        factory.veins = Map.copyOf(next);
        factory.firstMined.put(cell, 0L);
        factory.veinRevision++;
    }
    public static final long VEIN_COOLDOWN = java.time.Duration.ofDays(7).toMillis();
    synchronized long veinRevision(String id) { return requireFactory(id).veinRevision; }

    synchronized Map<Integer,Long> mineTimes(String id) { return Map.copyOf(requireFactory(id).firstMined); }

    synchronized long firstMined(String id,int cell) { return requireFactory(id).firstMined.getOrDefault(cell,-1L); }

    synchronized void recordMineTime(String id,int cell,long time) { requireFactory(id).firstMined.put(cell,time); }

    synchronized void resetVein(String id,UUID actor,int cell,long revision,long now) {
        var factory=managed(id,actor);
        if (!factory.veins.containsKey(cell) || factory.veinRevision!=revision) {
            throw new IllegalStateException("矿脉地图已更新，请重新选择");
        }
        long started=firstMined(id,cell);
        if (started<0) {
            throw new IllegalStateException("尚未核对旧矿点的开采记录");
        }
        if (started>0 && now-started<VEIN_COOLDOWN) {
            throw new IllegalStateException("距离首次开采尚未满 7 天");
        }
        var next=new HashMap<>(factory.veins);
        next.remove(cell);
        factory.veins=Map.copyOf(next);
        factory.firstMined.remove(cell);
        factory.veinRevision++;
    }

    synchronized long heatLock(String id) { return requireFactory(id).heatLock; }

    synchronized void heatLock(String id, long value) {
        var factory = requireFactory(id);
        factory.heatLock = value;
        if (value != 0) {
            factory.chunkPins = Set.of();
        }
    }

    synchronized Set<Integer> chunkPins(String id) { return requireFactory(id).chunkPins; }

    synchronized void setPin(String id, UUID actor, int cell, boolean add, int limit) {
        if (add && PublicFactory.ID.equals(id)) {
            throw new IllegalArgumentException(PublicFactory.NO_FORCE);
        }
        var factory = managed(id, actor);
        if (cell < 0 || cell >= 256) {
            throw new IllegalArgumentException("区块超出工厂边界");
        }
        if (add && !factory.chunkPins.contains(cell) && factory.chunkPins.size() >= limit) {
            throw new IllegalStateException(limit == 0 ? "工厂已停机，无法强加载" : "已达到当前负载阶段的强加载上限");
        }
        var pins = new HashSet<>(factory.chunkPins);
        if (add) {
            pins.add(cell);
        } else {
            pins.remove(cell);
        }
        factory.chunkPins = Set.copyOf(pins);
    }

    public synchronized boolean suspended(String dimension) { return requireFactory(dimension).suspended; }

    public synchronized void suspend(String dimension, boolean value) {
        var factory=requireFactory(dimension);
        factory.suspended=value;
        if (value && factory.heatLock!=0) {
            factory.chunkPins=Set.of();
        }
    }

    public synchronized void rename(String dimension, UUID actor, String suffix) {
        if (PublicFactory.ID.equals(dimension) && !PublicFactory.OWNER.equals(actor)) {
            throw new IllegalArgumentException("公共工厂的名称固定。");
        }
        var factory = managed(dimension, actor);
        if (suffix.length() > 64 || suffix.codePoints().anyMatch(c -> Character.isISOControl(c) || c == 0xa7)) {
            throw new IllegalArgumentException("名称最多 64 个字符，请使用普通文字");
        }
        factory.suffix = suffix.strip();
    }

    public synchronized void invite(String dimension, UUID actor, UUID invitee) {
        if (PublicFactory.ID.equals(dimension)) {
            throw new IllegalArgumentException("公共工厂无需邀请，请直接设置权限。");
        }
        Factory factory = requireFactory(dimension);
        requireManager(factory, actor);
        Objects.requireNonNull(invitee);
        if (actor.equals(invitee)) {
            throw new IllegalStateException("不能邀请自己");
        }
        if (isMember(dimension, invitee)) {
            throw new IllegalStateException("该玩家已经是这个工厂的成员");
        }
        factory.invitations.putIfAbsent(invitee, actor);
    }

    public synchronized void accept(String dimension, UUID player) {
        Factory factory = requireFactory(dimension);
        decline(dimension, player);
        factory.members.add(player);
    }

    public synchronized void decline(String dimension, UUID player) {
        if (requireFactory(dimension).invitations.remove(player) == null) {
            throw new IllegalStateException("这份邀请已处理或已撤回");
        }
    }

    public synchronized Map<String, UUID> inviteSenders(UUID player) {
        Map<String, UUID> result = new HashMap<>();
        factories.forEach((id, factory) -> {
            UUID sender = factory.invitations.get(player);
            if (sender != null) {
                result.put(id, sender);
            }
        });
        return Map.copyOf(result);
    }

    public synchronized boolean isMember(String dimension, UUID player) {
        Factory factory = factories.get(dimension);
        return factory != null && (factory.owner.equals(player) || factory.members.contains(player));
    }

    public synchronized Set<String> memberOf(UUID player) {
        Objects.requireNonNull(player);
        Set<String> result = new HashSet<>();
        factories.forEach((id, factory) -> {
            if (factory.members.contains(player)) {
                result.add(id);
            }
        });
        return Set.copyOf(result);
    }

    public synchronized Set<String> invitationsFor(UUID player) {
        return inviteSenders(player).keySet();
    }

    public synchronized Set<UUID> members(String dimension, UUID actor) {
        Factory factory = requireFactory(dimension);
        requireManager(factory, actor);
        return Set.copyOf(factory.members);
    }

    public synchronized Set<UUID> invitations(String dimension, UUID actor) {
        Factory factory = requireFactory(dimension);
        requireManager(factory, actor);
        return Set.copyOf(factory.invitations.keySet());
    }

    public synchronized void revoke(String dimension, UUID actor, UUID player) {
        if (PublicFactory.ID.equals(dimension)) {
            throw new IllegalArgumentException("公共工厂无需邀请，请直接设置权限。");
        }
        Factory factory = requireFactory(dimension);
        requireManager(factory, actor);
        if (factory.owner.equals(Objects.requireNonNull(player))) {
            throw new IllegalArgumentException("Cannot remove the owner");
        }
        removeMembership(factory, player);
    }

    public synchronized void leave(String dimension, UUID player) {
        Factory factory = requireFactory(dimension);
        if (factory.owner.equals(Objects.requireNonNull(player))) {
            throw new IllegalArgumentException("Owner cannot leave their own factory");
        }
        if (!factory.members.contains(player)) {
            throw new IllegalStateException("Player is not a member");
        }
        removeMembership(factory, player);
    }

    private static void removeMembership(Factory factory, UUID player) {
        factory.members.remove(player);
        factory.invitations.remove(player);
        // 撤销成员资格时须保留权限组的拒绝记录，避免玩家借退出工厂绕过限制。
        for (Group group : factory.byPlayer.getOrDefault(player, Set.of())) {
            group.players.remove(player);
            group.rules.forEach((name, allowed) -> {
                if (!allowed) {
                    factory.grants.computeIfAbsent(player, ignored -> new HashMap<>()).put(name, false);
                }
            });
        }
        factory.byPlayer.remove(player);
        Map<String, Boolean> grants = factory.grants.get(player);
        if (grants != null) {
            // 成员退出时须保留明确的拒绝记录，避免公共权限意外放行。
            grants.entrySet().removeIf(Map.Entry::getValue);
            if (grants.isEmpty()) {
                factory.grants.remove(player);
            }
        }
    }

    public synchronized boolean allows(String dimension, UUID player, String permission) {
        Factory factory = factories.get(dimension);
        if (factory == null) {
            return true;
        }
        return decide(factory, player, permission).allowed();
    }

    public synchronized PermissionDecision explain(String dimension, UUID actor, UUID player, String permission) {
        Factory factory = requireFactory(dimension);
        requireManager(factory, actor);
        if (!FactoryPermissions.individualPlayerPermissions().contains(permission) && !"admin".equals(permission)) {
            throw new IllegalArgumentException("Choose an individual player permission");
        }
        return decide(factory, Objects.requireNonNull(player), permission);
    }

    public synchronized PermissionDecision explainPublic(String dimension, UUID actor, String permission) {
        Factory factory = requireFactory(dimension);
        requireManager(factory, actor);
        if (!FactoryPermissions.environmentPermissions().contains(permission)) {
            throw new IllegalArgumentException("Unknown public permission");
        }
        Boolean value = factory.publicPermissions.get(permission);
        return value == null ? new PermissionDecision(PublicFactory.defaultRule(factory.owner, permission), PermissionSource.DEFAULT)
            : new PermissionDecision(value, PermissionSource.PUBLIC);
    }

    private static PermissionDecision decide(Factory factory, UUID player, String permission) {
        if (factory.owner.equals(player)) {
            return new PermissionDecision(true, PermissionSource.OWNER);
        }
        Boolean explicit = factory.grants.getOrDefault(player, Map.of()).get(permission);
        if (explicit != null) {
            return new PermissionDecision(explicit, PermissionSource.EXPLICIT);
        }
        boolean groupAllows = false;
        for (Group group : factory.byPlayer.getOrDefault(player, Set.of())) {
            Boolean rule = group.rules.get(permission);
            if (rule == null) {
                continue;
            }
            if (!rule) {
                return new PermissionDecision(false, PermissionSource.GROUP);
            }
            groupAllows = true;
        }
        if (groupAllows) {
            return new PermissionDecision(true, PermissionSource.GROUP);
        }
        if (factory.members.contains(player) && FactoryPermissions.individualPlayerPermissions().contains(permission)) {
            return new PermissionDecision(true, PermissionSource.MEMBER);
        }
        Boolean publicValue = factory.publicPermissions.get(permission);
        return publicValue == null ? new PermissionDecision(PublicFactory.defaultRule(factory.owner, permission), PermissionSource.DEFAULT)
            : new PermissionDecision(publicValue, PermissionSource.PUBLIC);
    }

    public synchronized boolean allowsPublic(String dimension, String permission) {
        Factory factory = factories.get(dimension);
        return factory == null || factory.publicPermissions.getOrDefault(permission, PublicFactory.defaultRule(factory.owner, permission));
    }

    /** 假玩家可以使用明确授予其 UUID 的权限，但不会继承工厂主或成员的权限。 */
    public synchronized boolean allowsFakePlayer(String dimension, UUID player, String permission) {
        Factory factory = factories.get(dimension);
        if (factory == null) {
            return false;
        }
        Boolean explicit = factory.grants.getOrDefault(player, Map.of()).get(permission);
        return explicit != null ? explicit
            : factory.publicPermissions.getOrDefault(permission, PublicFactory.defaultRule(factory.owner, permission));
    }

    public synchronized void setPermission(String dimension, UUID actor, UUID player, String permission, boolean allowed) {
        PublicFactory.checkRule(dimension, actor, permission);
        Factory factory = requireFactory(dimension);
        requireManager(factory, actor);
        Objects.requireNonNull(player);
        Objects.requireNonNull(permission);
        if (!FactoryPermissions.playerPermissions().contains(permission)) {
            throw new IllegalArgumentException("Unknown or non-player permission: " + permission);
        }
        Map<String, Boolean> grants = factory.grants.computeIfAbsent(player, unused -> new HashMap<>());
        if (permission.equals("trusted") || permission.equals("all")) {
            FactoryPermissions.individualPlayerPermissions().stream()
                .filter(name -> !PublicFactory.ID.equals(dimension) || !PublicFactory.fixed(name))
                .forEach(name -> grants.put(name, allowed));
            if (permission.equals("all")) {
                grants.put("admin", allowed);
            }
        } else {
            grants.put(permission, allowed);
        }
    }

    public synchronized void clearPermission(String dimension, UUID actor, UUID player, String permission) {
        PublicFactory.checkRule(dimension, actor, permission);
        Factory factory = requireFactory(dimension);
        requireManager(factory, actor);
        Map<String, Boolean> grants = factory.grants.get(player);
        if (grants == null) {
            return;
        }
        if (permission.equals("trusted") || permission.equals("all")) {
            FactoryPermissions.individualPlayerPermissions().forEach(grants::remove);
            if (permission.equals("all")) {
                grants.remove("admin");
            }
        } else {
            grants.remove(permission);
        }
        if (grants.isEmpty()) {
            factory.grants.remove(player);
        }
    }

    public synchronized void setPublicPermission(String dimension, UUID actor, String permission, boolean allowed) {
        PublicFactory.checkRule(dimension, actor, permission);
        Factory factory = requireFactory(dimension);
        requireManager(factory, actor);
        Objects.requireNonNull(permission);
        if (!FactoryPermissions.environmentPermissions().contains(permission)) {
            throw new IllegalArgumentException("Unknown or non-public permission: " + permission);
        }
        factory.publicPermissions.put(permission, allowed);
    }

    public synchronized void clearPublicPermission(String dimension, UUID actor, String permission) {
        PublicFactory.checkRule(dimension, actor, permission);
        Factory factory = requireFactory(dimension);
        requireManager(factory, actor);
        if (!FactoryPermissions.environmentPermissions().contains(permission)) {
            throw new IllegalArgumentException("Unknown or non-public permission: " + permission);
        }
        factory.publicPermissions.remove(permission);
    }

    public synchronized CompoundTag write() {
        CompoundTag root = new CompoundTag();
        root.putInt("version", 3);
        ListTag list = new ListTag();
        factories.forEach((dimension, factory) -> {
            CompoundTag entry = new CompoundTag();
            entry.putString("dimension", dimension);
            entry.putUUID("owner", factory.owner);
            entry.putInt("slot", factory.slot);
            if (!factory.noticeFrom.isEmpty()) {
                entry.putString("unlock_notice_from", factory.noticeFrom);
            }
            entry.putString("name_suffix", factory.suffix);
            entry.putLong("vein_revision",factory.veinRevision);
            var times=new CompoundTag();
            factory.firstMined.forEach((cell, time)->times.putLong(cell.toString(),time));
            entry.put("vein_first_mined",times);
            if (!factory.chunkPins.isEmpty()) {
                entry.putIntArray("chunk_pins",factory.chunkPins.stream().mapToInt(Integer::intValue).toArray());
            }
            if (!factory.veins.isEmpty()) {
                var veins = new CompoundTag();
                factory.veins.forEach((cell, kind) -> veins.putString(cell.toString(), kind.name()));
                entry.put("planned_veins", veins);
            }
            if (factory.heatLock != 0) {
                entry.putLong("heat_lock", factory.heatLock);
            }
            entry.putBoolean("suspended", factory.suspended);
            entry.put("members", uuids(factory.members));
            ListTag invitations = new ListTag();
            factory.invitations.forEach((recipient, sender) -> {
                CompoundTag invitation = new CompoundTag();
                invitation.putUUID("id", recipient);
                invitation.putUUID("sender", sender);
                invitations.add(invitation);
            });
            entry.put("invitations", invitations);
            ListTag permissions = new ListTag();
            factory.grants.forEach((player, values) -> values.forEach((permission, allowed) -> {
                CompoundTag grant = new CompoundTag();
                grant.putUUID("player", player);
                grant.putString("permission", permission);
                grant.putBoolean("allowed", allowed);
                permissions.add(grant);
            }));
            entry.put("grants", permissions);
            ListTag publicPermissions = new ListTag();
            factory.publicPermissions.forEach((permission, allowed) -> {
                CompoundTag grant = new CompoundTag();
                grant.putString("permission", permission);
                grant.putBoolean("allowed", allowed);
                publicPermissions.add(grant);
            });
            entry.put("public_permissions", publicPermissions);
            CompoundTag groups = new CompoundTag();
            factory.groups.forEach((name, group) -> {
                CompoundTag data = new CompoundTag();
                data.put("players", uuids(group.players));
                CompoundTag rules = new CompoundTag();
                group.rules.forEach(rules::putBoolean);
                data.put("rules", rules);
                groups.put(name, data);
            });
            entry.put("groups", groups);
            list.add(entry);
        });
        var preferences = new CompoundTag();
        destinations.forEach((player, dimension) -> preferences.putString(player.toString(), dimension));
        root.put("gear_destinations", preferences);
        root.put("factories", list);
        return root;
    }

    public static FactoryRegistry read(CompoundTag root) {
        int version = root.getInt("version");
        if (!root.contains("version", Tag.TAG_INT) || version < 1 || version > 3 || !root.contains("factories", Tag.TAG_LIST)) {
            throw new IllegalArgumentException("Unsupported or missing factory registry data");
        }
        FactoryRegistry result = new FactoryRegistry();
        var preferences = root.getCompound("gear_destinations");
        for (String key : preferences.getAllKeys()) result.setDestination(UUID.fromString(key), preferences.getString(key));
        ListTag factories = requireCompoundList(root, "factories");
        for (int i = 0; i < factories.size(); i++) {
            CompoundTag entry = factories.getCompound(i);
            if (!entry.hasUUID("owner") || !entry.contains("dimension", Tag.TAG_STRING)
                    || !entry.contains("members", Tag.TAG_LIST) || !entry.contains("invitations", Tag.TAG_LIST)
                    || !entry.contains("grants", Tag.TAG_LIST) || !entry.contains("public_permissions", Tag.TAG_LIST)) {
                throw new IllegalArgumentException("Invalid factory entry");
            }
            String dimension = entry.getString("dimension");
            UUID owner = entry.getUUID("owner");
            result.registerSlot(dimension, owner, version < 3 ? 1 : entry.getInt("slot"));
            Factory factory = result.requireFactory(dimension);
            factory.noticeFrom = entry.getString("unlock_notice_from");
            for (int cell : entry.getIntArray("chunk_pins")) result.setPin(dimension, owner, cell, true, 40);
            var veins = entry.getCompound("planned_veins");
            for (String cell : veins.getAllKeys())
                result.placeVein(dimension, owner, Integer.parseInt(cell), FactoryVein.valueOf(veins.getString(cell)));
            factory.veinRevision=entry.getLong("vein_revision");
            factory.firstMined.clear(); // 旧存档需要读取原区块的开采计数。
            var times=entry.getCompound("vein_first_mined");
            for (int cell : factory.veins.keySet()) {
                String key=Integer.toString(cell);
                if (times.contains(key,Tag.TAG_LONG)) {
                    factory.firstMined.put(cell,times.getLong(key));
                }
            }
            result.rename(dimension, owner, entry.getString("name_suffix"));
            factory.heatLock = entry.getLong("heat_lock");
            factory.suspended = entry.getBoolean("suspended");
            if (version >= 2) {
                if (!entry.contains("groups", Tag.TAG_COMPOUND)) {
                    throw new IllegalArgumentException("Missing permission groups");
                }
                var groups = entry.getCompound("groups");
                for (String name : groups.getAllKeys()) {
                    result.createGroup(dimension, owner, name);
                    var data = groups.getCompound(name);
                    var group = factory.groups.get(name);
                    readUuids(requireCompoundList(data, "players"), group.players);
                    for (UUID player : group.players) factory.byPlayer.computeIfAbsent(player, ignored -> new HashSet<>()).add(group);
                    if (!data.contains("rules", Tag.TAG_COMPOUND)) {
                        throw new IllegalArgumentException("Missing group rules");
                    }
                    var rules = data.getCompound("rules");
                    for (String rule : rules.getAllKeys()) {
                        if (!rules.contains(rule, Tag.TAG_BYTE)) {
                            throw new IllegalArgumentException("Invalid group rule");
                        }
                        result.setGroupRule(dimension, owner, name, rule, rules.getBoolean(rule));
                    }
                }
            }
            readUuids(requireCompoundList(entry, "members"), factory.members);
            for (var tag : requireCompoundList(entry, "invitations")) {
                var invitation = (CompoundTag) tag;
                // 旧存档只记录了接收人。
                UUID sender = invitation.contains("sender") ? invitation.getUUID("sender") : owner;
                if (!invitation.hasUUID("id") || factory.invitations.put(invitation.getUUID("id"), sender) != null) {
                    throw new IllegalArgumentException("Invalid factory invitation");
                }
            }
            ListTag grants = requireCompoundList(entry, "grants");
            for (int j = 0; j < grants.size(); j++) {
                CompoundTag grant = grants.getCompound(j);
                if (!grant.hasUUID("player") || !grant.contains("permission", Tag.TAG_STRING) || grant.getString("permission").isBlank() || !grant.contains("allowed", Tag.TAG_BYTE)) {
                    throw new IllegalArgumentException("Invalid factory permission");
                }
                result.setPermission(dimension, owner, grant.getUUID("player"), grant.getString("permission"), grant.getBoolean("allowed"));
            }
            ListTag publicGrants = requireCompoundList(entry, "public_permissions");
            for (int j = 0; j < publicGrants.size(); j++) {
                CompoundTag grant = publicGrants.getCompound(j);
                if (!grant.contains("permission", Tag.TAG_STRING) || grant.getString("permission").isBlank() || !grant.contains("allowed", Tag.TAG_BYTE)) {
                    throw new IllegalArgumentException("Invalid public factory permission");
                }
                result.setPublicPermission(dimension, owner, grant.getString("permission"), grant.getBoolean("allowed"));
            }
        }
        for (var slots : result.owned.values()) {
            if (slots.firstKey() != 1 || slots.lastKey() != slots.size()) {
                throw new IllegalArgumentException("Missing factory slot");
            }
        }
        for (Factory factory : result.factories.values()) {
            if (!factory.noticeFrom.isEmpty() && result.ownerOf(factory.noticeFrom).filter(factory.owner::equals).isEmpty()) {
                throw new IllegalArgumentException("Invalid factory unlock notice");
            }
        }
        return result;
    }

    private static ListTag uuids(Set<UUID> values) {
        ListTag list = new ListTag();
        for (UUID value : values) { CompoundTag entry = new CompoundTag(); entry.putUUID("id", value); list.add(entry); }
        return list;
    }

    private static ListTag requireCompoundList(CompoundTag source, String key) {
        Tag tag = source.get(key);
        if (!(tag instanceof ListTag list) || (!list.isEmpty() && list.getElementType() != Tag.TAG_COMPOUND)) {
            throw new IllegalArgumentException("Invalid factory list: " + key);
        }
        return list;
    }

    private static void readUuids(ListTag list, Set<UUID> destination) {
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            if (!entry.hasUUID("id") || !destination.add(entry.getUUID("id"))) {
                throw new IllegalArgumentException("Invalid factory player list");
            }
        }
    }

    private Factory requireFactory(String dimension) {
        Factory factory = factories.get(dimension);
        if (factory == null) {
            throw new IllegalStateException("Factory dimension is not registered");
        }
        return factory;
    }

    public synchronized boolean canManage(String dimension, UUID actor) {
        Factory factory = factories.get(dimension);
        return factory != null && isManager(factory, actor);
    }

    public synchronized Set<String> delegatedTo(UUID actor) {
        Objects.requireNonNull(actor);
        Set<String> result = new HashSet<>();
        factories.forEach((dimension, factory) -> {
            if (!factory.owner.equals(actor) && isManager(factory, actor)) {
                result.add(dimension);
            }
        });
        return Set.copyOf(result);
    }

    private static boolean isManager(Factory factory, UUID actor) {
        return actor != null && (factory.owner.equals(actor)
            || Boolean.TRUE.equals(factory.grants.getOrDefault(actor, Map.of()).get("admin")));
    }

    private static void requireManager(Factory factory, UUID actor) {
        if (!isManager(factory, actor)) {
            throw new SecurityException("Only the owner or an authorized administrator may manage this factory");
        }
    }

    private static final class Factory {
        final UUID owner;
        final int slot;
        Map<Integer, FactoryVein> veins = Map.of();
        final Map<Integer,Long> firstMined=new HashMap<>();
        long veinRevision;
        Set<Integer> chunkPins = Set.of();
        String noticeFrom = "";
        final Map<UUID, UUID> invitations = new HashMap<>();
        final Set<UUID> members = new HashSet<>();
        final Map<UUID, Map<String, Boolean>> grants = new HashMap<>();
        final Map<String, Boolean> publicPermissions = new HashMap<>();
        final Map<String, Group> groups = new HashMap<>();
        final Map<UUID, Set<Group>> byPlayer = new HashMap<>();
        String suffix = "";
        long heatLock; // 未锁定时为零；锁定后记录最早可试运行的 Unix 时间戳（毫秒）。
        boolean suspended;
        Factory(UUID owner, int slot) { this.owner = owner; this.slot = slot; }
    }

    private static final class Group {
        final Map<String, Boolean> rules = new HashMap<>();
        final Set<UUID> players = new HashSet<>();
    }
    public record GroupView(Map<String, Boolean> rules, Set<UUID> players) {}

    private Factory managed(String dimension, UUID actor) {
        Factory factory = requireFactory(dimension);
        requireManager(factory, actor);
        return factory;
    }

    private Group group(String dimension, UUID actor, String name) {
        Group group = managed(dimension, actor).groups.get(name);
        if (group == null) {
            throw new IllegalArgumentException("权限组不存在");
        }
        return group;
    }

    public synchronized Set<String> groups(String dimension, UUID actor) {
        return Set.copyOf(managed(dimension, actor).groups.keySet());
    }

    public synchronized GroupView groupView(String dimension, UUID actor, String name) {
        Group g = group(dimension, actor, name);
        return new GroupView(Map.copyOf(g.rules), Set.copyOf(g.players));
    }

    public synchronized void createGroup(String dimension, UUID actor, String name) {
        var factory = managed(dimension, actor);
        if (name.isBlank() || !name.equals(name.strip()) || name.length() > 32 || name.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("组名须为 1 至 32 个字符，首尾不能有空格");
        }
        if (factory.groups.putIfAbsent(name, new Group()) != null) {
            throw new IllegalArgumentException("权限组已存在");
        }
    }

    public synchronized void deleteGroup(String dimension, UUID actor, String name) {
        Factory factory = managed(dimension, actor);
        Group g = factory.groups.remove(name);
        if (g == null) {
            throw new IllegalArgumentException("权限组不存在");
        }
        for (UUID player : g.players) forgetGroup(factory, player, g);
    }

    public synchronized void setGroupRule(String dimension, UUID actor, String name, String permission, @Nullable Boolean allowed) {
        PublicFactory.checkRule(dimension, actor, permission);
        var g = group(dimension, actor, name);
        if (!FactoryPermissions.individualPlayerPermissions().contains(permission)) {
            throw new IllegalArgumentException("请选择玩家操作权限");
        }
        if (allowed == null) {
            g.rules.remove(permission);
        } else {
            g.rules.put(permission, allowed);
        }
    }

    public synchronized void groupMember(String dimension, UUID actor, String name, UUID player, boolean add) {
        Group g = group(dimension, actor, name);
        Factory factory = requireFactory(dimension);
        if (factory.owner.equals(player)) {
            throw new IllegalArgumentException("工厂主人已拥有全部权限");
        }
        if (add) {
            if (!g.players.add(player)) {
                return;
            }
            factory.byPlayer.computeIfAbsent(player, ignored -> new HashSet<>()).add(g);
        } else {
            if (!g.players.remove(player)) {
                throw new IllegalArgumentException("该玩家不在组内");
            }
            forgetGroup(factory, player, g);
        }
    }

    private static void forgetGroup(Factory factory, UUID player, Group group) {
        var assigned = factory.byPlayer.get(player);
        assigned.remove(group);
        if (assigned.isEmpty()) {
            factory.byPlayer.remove(player);
        }
    }
}
