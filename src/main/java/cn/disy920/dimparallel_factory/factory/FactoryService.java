package cn.disy920.dimparallel_factory.factory;

import cn.disy920.dimparallel_factory.factory.permission.FactoryAccess;
import cn.disy920.dimparallel_factory.factory.travel.FactoryTravel;
import cn.disy920.dimparallel_factory.factory.vein.FactoryVein;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import org.jetbrains.annotations.Nullable;

/** 依次处理修改，注册表原子保存成功后才发布新状态。 */
public final class FactoryService {
    private final Path file;
    private volatile FactoryRegistry registry;
    private final java.util.Map<UUID,String> offlineLegacyDestinations = new java.util.HashMap<>();

    private static final String LEGACY_DESTINATION = "dimparallel_gear_destination";

    public String destination(MinecraftServer server, UUID id) {
        String stored = registry.destination(id);
        if (stored != null) {
            return stored;
        }
        var online = server.getPlayerList().getPlayer(id);
        if (online != null) {
            return FactoryTravel.persisted(online).getString(LEGACY_DESTINATION);
        }
        return offlineLegacyDestinations.computeIfAbsent(id, player -> {
            var path = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_DATA_DIR).resolve(player + ".dat");
            if (java.nio.file.Files.notExists(path)) {
                return "";
            }
            try {
                var tag = net.minecraft.nbt.NbtIo.readCompressed(path, net.minecraft.nbt.NbtAccounter.create(64L * 1024 * 1024));
                return tag.getCompound("NeoForgeData").getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG)
                    .getString(LEGACY_DESTINATION);
            } catch (IOException e) {
                throw new IllegalStateException("无法读取玩家原来的传送地", e);
            }
        });
    }

    public synchronized void setDestination(UUID player, String dimension) throws IOException {
        mutate(candidate -> candidate.setDestination(player, dimension));
        offlineLegacyDestinations.remove(player);
    }

    private FactoryService(Path file, FactoryRegistry registry) {
        this.file = file;
        this.registry = registry;
    }

    public static FactoryService open(Path file) throws IOException {
        Path path = Objects.requireNonNull(file).toAbsolutePath().normalize();
        return new FactoryService(path, FactoryStore.load(path));
    }

    public synchronized boolean createPublic() throws IOException {
        if (registry.ownerOf(PublicFactory.ID).isPresent()) {
            return false;
        }
        mutate(candidate -> candidate.register(PublicFactory.ID, PublicFactory.OWNER));
        return true;
    }

    public synchronized void register(String dimension, UUID owner) throws IOException {
        if (PublicFactory.ID.equals(dimension) || PublicFactory.OWNER.equals(owner)) {
            throw new IllegalArgumentException("请使用 /factory create-public 创建公共工厂。");
        }
        if (ResourceLocation.tryParse(dimension) == null || !dimension.contains(":")) {
            throw new IllegalArgumentException("Invalid factory dimension ID");
        }
        mutate(candidate -> candidate.register(dimension, owner));
    }

    /** 玩家尚无自有工厂时才为其分配固定的私人维度。 */
    public synchronized String ensureOwned(UUID owner) throws IOException {
        Objects.requireNonNull(owner);
        var existing = registry.ownedBy(owner);
        if (existing.isPresent()) {
            return existing.get();
        }
        String dimension = "dimparallel_factory:factory/" + owner.toString().replace("-", "");
        mutate(candidate -> candidate.register(dimension, owner));
        return dimension;
    }

    public synchronized void invite(String dimension, UUID actor, UUID player) throws IOException {
        mutate(candidate -> candidate.invite(dimension, actor, player));
    }

    public synchronized void accept(String dimension, UUID player) throws IOException {
        mutate(candidate -> candidate.accept(dimension, player));
    }

    public synchronized int inviteAll(java.util.List<String> dimensions, UUID actor, UUID player) throws IOException {
        if (actor.equals(player)) {
            throw new IllegalArgumentException("不能邀请自己");
        }
        var pending = registry.invitationsFor(player);
        var fresh = new java.util.LinkedHashSet<String>();
        for (String id : dimensions) {
            if (!registry.canManage(id, actor)) {
                throw new SecurityException("你没有这个工厂的邀请权限");
            }
            if (!registry.isMember(id, player) && !pending.contains(id)) {
                fresh.add(id);
            }
        }
        if (!fresh.isEmpty()) {
            mutate(candidate -> fresh.forEach(id -> candidate.invite(id, actor, player)));
        }
        return fresh.size();
    }

    public synchronized void decline(String dimension, UUID player) throws IOException {
        mutate(candidate -> candidate.decline(dimension, player));
    }

    public java.util.Map<String, UUID> inviteSenders(UUID player) { return registry.inviteSenders(player); }

    public synchronized void revoke(String dimension, UUID actor, UUID player) throws IOException {
        mutate(candidate -> candidate.revoke(dimension, actor, player));
    }

    public synchronized void leave(String dimension, UUID player) throws IOException {
        mutate(candidate -> candidate.leave(dimension, player));
    }

    /** 在独立快照上预览。预览结果不会发布或写入存档。 */
    public synchronized boolean allowsAfterRevoke(String dimension, UUID actor, UUID player, String permission) {
        FactoryRegistry candidate = FactoryRegistry.read(registry.write());
        candidate.revoke(dimension, actor, player);
        return FactoryAccess.allows(candidate, true, dimension, player, permission, false);
    }

    public synchronized boolean allowsAfterLeave(String dimension, UUID player, String permission) {
        FactoryRegistry candidate = FactoryRegistry.read(registry.write());
        candidate.leave(dimension, player);
        return FactoryAccess.allows(candidate, true, dimension, player, permission, false);
    }

    public synchronized boolean allowsAfterClear(String dimension, UUID actor, UUID player, String permission) {
        FactoryRegistry candidate = FactoryRegistry.read(registry.write());
        candidate.clearPermission(dimension, actor, player, permission);
        return FactoryAccess.allows(candidate, true, dimension, player, permission, false);
    }

    public synchronized boolean allowsStayAfterClear(String dimension, UUID actor, UUID player, String permission) {
        FactoryRegistry candidate = FactoryRegistry.read(registry.write());
        candidate.clearPermission(dimension, actor, player, permission);
        return FactoryAccess.allows(candidate, true, dimension, player, "teleport", false)
            && FactoryAccess.allows(candidate, true, dimension, player, "move", false);
    }

    public synchronized boolean allowsStayAfterSet(String dimension, UUID actor, UUID player, String permission, boolean allowed) {
        FactoryRegistry candidate = FactoryRegistry.read(registry.write());
        candidate.setPermission(dimension, actor, player, permission, allowed);
        return FactoryAccess.allows(candidate, true, dimension, player, "teleport", false)
            && FactoryAccess.allows(candidate, true, dimension, player, "move", false);
    }

    public synchronized boolean allowsAfterPublicSet(String dimension, UUID actor, UUID player,
                                                     String permission, boolean allowed) {
        FactoryRegistry candidate = FactoryRegistry.read(registry.write());
        candidate.setPublicPermission(dimension, actor, permission, allowed);
        return FactoryAccess.allows(candidate, true, dimension, player, permission, false);
    }

    public synchronized void setPermission(String dimension, UUID actor, UUID player, String permission, boolean allowed) throws IOException {
        mutate(candidate -> candidate.setPermission(dimension, actor, player, permission, allowed));
    }

    public synchronized void clearPermission(String dimension, UUID actor, UUID player, String permission) throws IOException {
        mutate(candidate -> candidate.clearPermission(dimension, actor, player, permission));
    }

    public synchronized void setPublicPermission(String dimension, UUID actor, String permission, boolean allowed) throws IOException {
        mutate(candidate -> candidate.setPublicPermission(dimension, actor, permission, allowed));
    }

    public synchronized void clearPublicPermission(String dimension, UUID actor, String permission) throws IOException {
        mutate(candidate -> candidate.clearPublicPermission(dimension, actor, permission));
    }

    public Optional<String> ownedBy(UUID owner) { return registry.ownedBy(owner); }

    public java.util.List<String> ownedFactories(UUID owner) { return registry.ownedFactories(owner); }

    public int slot(String id) { return registry.slot(id); }

    public synchronized Optional<String> unlockForPressure(String source, java.util.function.Predicate<String> occupied) throws IOException {
        if (PublicFactory.ID.equals(source)) {
            return Optional.empty();
        }
        UUID owner = registry.ownerOf(source).orElseThrow();
        int next = registry.ownedFactories(owner).size() + 1;
        if (next > FactoryRegistry.MAX_FACTORIES) {
            return Optional.empty();
        }
        String available = availableFactoryId(owner, next, occupied);
        mutate(candidate -> candidate.unlock(available, source));
        return Optional.of(available);
    }

    public synchronized String addForPlayer(UUID owner, int expectedCount, java.util.function.Predicate<String> occupied) throws IOException {
        int count = registry.ownedFactories(owner).size();
        if (count >= FactoryRegistry.MAX_FACTORIES) {
            throw new IllegalStateException("该玩家已拥有 3 个工厂维度");
        }
        if (count != expectedCount) {
            throw new IllegalStateException("工厂数量已更新，请核对后再添加");
        }
        String id = availableFactoryId(owner, count + 1, occupied);
        mutate(candidate -> candidate.addOwned(id, owner));
        return id;
    }

    private String availableFactoryId(UUID owner, int next, java.util.function.Predicate<String> occupied) {
        String base = "dimparallel_factory:factory/" + owner.toString().replace("-", "") + (next == 1 ? "" : "_" + next);
        String id = base;
        while (registry.ownerOf(id).isPresent() || occupied.test(id)) id = base + "_" + UUID.randomUUID();
        return id;
    }

    public String noticeFrom(String id) { return registry.noticeFrom(id); }

    public synchronized void clearNotices(java.util.List<String> ids) throws IOException {
        if (!ids.isEmpty()) {
            mutate(candidate -> ids.forEach(candidate::clearNotice));
        }
    }

    public String suffix(String dimension) { return registry.suffix(dimension); }

    public synchronized void rename(String dimension, UUID actor, String suffix) throws IOException {
        mutate(candidate -> candidate.rename(dimension, actor, suffix));
    }

    public long heatLock(String id) { return registry.heatLock(id); }

    java.util.Set<Integer> chunkPins(String id) { return registry.chunkPins(id); }

    synchronized void setPin(String id, UUID actor, int cell, boolean add, int limit) throws IOException {
        setPins(id,actor,Set.of(cell),add,limit);
    }

    synchronized void setPins(String id, UUID actor, Set<Integer> cells, boolean add, int limit) throws IOException {
        mutate(candidate -> {
            for (int cell : cells) candidate.setPin(id,actor,cell,add,limit);
        });
    }

    public synchronized void heatLock(String id, long value) throws IOException {
        mutate(candidate -> candidate.heatLock(id, value));
    }

    public boolean suspended(String dimension) { return registry.suspended(dimension); }

    public synchronized void suspend(String dimension, boolean value) throws IOException {
        if (value != suspended(dimension)) {
            mutate(candidate -> candidate.suspend(dimension, value));
        }
    }

    public Optional<UUID> ownerOf(String dimension) { return registry.ownerOf(dimension); }

    public Set<String> dimensions() { return registry.dimensions(); }

    public Set<String> memberOf(UUID player) { return registry.memberOf(player); }

    public Set<String> invitationsFor(UUID player) { return registry.invitationsFor(player); }

    public Set<UUID> members(String dimension, UUID actor) { return registry.members(dimension, actor); }

    public Set<UUID> invitations(String dimension, UUID actor) { return registry.invitations(dimension, actor); }

    public boolean isMember(String dimension, UUID player) { return registry.isMember(dimension, player); }

    public boolean canManage(String dimension, UUID player) { return registry.canManage(dimension, player); }

    public java.util.Map<Integer, FactoryVein> veins(String dimension) { return registry.veins(dimension); }

    public long veinRevision(String id) { return registry.veinRevision(id); }

    public long firstMined(String id,int cell) { return registry.firstMined(id,cell); }

    public java.util.Map<Integer,Long> mineTimes(String id) { return registry.mineTimes(id); }

    public synchronized void recordMineTime(String id,int cell,FactoryVein kind,long time) {
        if (registry.veins(id).get(cell)!=kind) {
            return;
        }
        long previous=registry.firstMined(id,cell);
        if (previous>0 || previous==time) {
            return;
        }
        try { mutate(candidate->candidate.recordMineTime(id,cell,time)); }
        catch (IOException e) { throw new java.io.UncheckedIOException("无法保存矿脉首次开采记录",e); }
    }

    public synchronized void resetVein(String id,UUID actor,int cell,long revision,long now) throws IOException {
        mutate(candidate->candidate.resetVein(id,actor,cell,revision,now));
    }

    public synchronized void placeVein(String dimension, UUID actor, int cell, FactoryVein kind) throws IOException {
        mutate(candidate -> candidate.placeVein(dimension, actor, cell, kind));
    }

    public FactoryRegistry.PermissionDecision explain(String dimension, UUID actor, UUID player, String permission) {
        return registry.explain(dimension, actor, player, permission);
    }

    public FactoryRegistry.PermissionDecision explainPublic(String dimension, UUID actor, String permission) {
        return registry.explainPublic(dimension, actor, permission);
    }

    public Set<String> delegatedTo(UUID player) { return registry.delegatedTo(player); }

    public Set<String> groups(String dimension, UUID actor) { return registry.groups(dimension, actor); }

    public FactoryRegistry.GroupView groupView(String dimension, UUID actor, String name) {
        return registry.groupView(dimension, actor, name);
    }

    public synchronized void changeGroup(Consumer<FactoryRegistry> change, Consumer<FactoryRegistry> beforeSave) throws IOException {
        FactoryRegistry previous = registry;
        FactoryRegistry candidate = FactoryRegistry.read(previous.write());
        change.accept(candidate);
        beforeSave.accept(candidate);
        if (registry != previous) {
            throw new IllegalStateException("工厂权限已更新，请重试");
        }
        FactoryStore.save(file, candidate);
        registry = candidate;
    }

    public boolean allows(String dimension, UUID player, String permission) { return registry.allows(dimension, player, permission); }

    public boolean permits(boolean factoryDimension, String dimension, @Nullable UUID player, String permission, boolean bypass) {
        FactoryRegistry snapshot = registry;
        return FactoryAccess.allows(snapshot, factoryDimension, dimension, player, permission, bypass);
    }

    public boolean permitsFakePlayer(boolean factoryDimension, String dimension, @Nullable UUID player, String permission) {
        return FactoryAccess.allowsFakePlayer(registry, factoryDimension, dimension, player, permission);
    }

    private void mutate(Consumer<FactoryRegistry> operation) throws IOException {
        FactoryRegistry candidate = FactoryRegistry.read(registry.write());
        operation.accept(candidate);
        FactoryStore.save(file, candidate);
        registry = candidate;
    }
}
