package cn.disy920.dimparallel_factory.freight;

import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.FactoryService;
import cn.disy920.dimparallel_factory.factory.performance.FactoryHeatControl;
import cn.disy920.dimparallel_factory.freight.TerminalEntity.End;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNull;

public final class FreightNetwork {
    static final TagKey<Item> PACKAGES = TagKey.create(Registries.ITEM, ResourceLocation.parse("create:packages"));
    private static final Map<MinecraftServer, FreightNetwork> NETWORKS = new ConcurrentHashMap<>();
    private final MinecraftServer server;
    private final FactoryService factories;
    private final FreightJournal journal;
    private final Map<End, TerminalEntity> online = new ConcurrentHashMap<>();
    private final Map<End, Route> routes = new ConcurrentHashMap<>();
    private final Map<UUID, Parcel> pending = new ConcurrentHashMap<>();
    private final Map<UUID, Selection> selections = new ConcurrentHashMap<>();
    private final Queue<End> updates = new ConcurrentLinkedQueue<>();
    private final Set<End> scheduled = ConcurrentHashMap.newKeySet();
    private final Set<End> pulses = ConcurrentHashMap.newKeySet();
    private volatile boolean failed;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(runnable -> {
        var thread = new Thread(runnable, "factory-freight-save");
        thread.setDaemon(true);
        return thread;
    });
    private boolean checkpointRequested;
    private final ExecutorService cleaner = Executors.newSingleThreadExecutor(runnable -> {
        var thread = new Thread(runnable, "factory-freight-cleanup");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean sessionUsed;
    private record Selection(UUID token, End end) {}
    private static final class Route {
        final UUID id, owner;
        final End source, target;
        @Nullable Parcel cargo;
        final Deque<Parcel> backlog = new ArrayDeque<>();
        CompletableFuture<Void> write;
        long highestIssued;
        boolean arrived;
        Route(UUID id, UUID owner, End source, End target) {
            this.id = id; this.owner = owner; this.source = source; this.target = target;
        }

        CompoundTag save() {
            var tag = new CompoundTag();
            tag.putUUID("owner", owner);
            tag.put("source", source.save()); tag.put("target", target.save());
            return tag;
        }
    }
    private record Parcel(UUID id, UUID owner, UUID route, CompoundTag stack, long sequence, boolean retry) {
        CompoundTag save(UUID session, boolean outgoing) {
            var tag = new CompoundTag();
            tag.putUUID("session", session); tag.putUUID("owner", owner); tag.putUUID("route", route);
            tag.put("stack", stack); tag.putBoolean("outgoing", outgoing);
            tag.putLong("sequence", sequence);
            return tag;
        }
    }
    private final Map<UUID, Route> byId = new ConcurrentHashMap<>();
    public static @Nullable FreightNetwork get(@NotNull MinecraftServer server) { return NETWORKS.get(server); }

    static String unavailableReason() {
        return cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled() ? "error" : "disabled";
    }

    public static void start(MinecraftServer server) throws IOException {
        var network = new FreightNetwork(server);
        NETWORKS.put(server, network);
        // The spawn area can be loaded before ServerStartedEvent.
        for (var level : server.getAllLevels()) {
            for (End end : network.routes.keySet()) {
                if (!level.dimension().location().toString().equals(end.dimension())) {
                    continue;
                }
                var pos = BlockPos.of(end.pos());
                var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                if (chunk != null && chunk.getBlockEntity(pos) instanceof TerminalEntity terminal && end.equals(terminal.end())) {
                    network.online(terminal);
                }
            }
        }
    }

    public static void stop(MinecraftServer server) {
        var network = NETWORKS.remove(server);
        if (network != null) {
            network.writer.close();
            network.cleaner.close();
        }
    }

    private FreightNetwork(MinecraftServer server) throws IOException {
        this.server = server;
        factories = FactoryRuntime.require(server);
        journal = new FreightJournal(cn.disy920.dimparallel_factory.ModIdentity.storage(server.getWorldPath(LevelResource.ROOT).resolve("data"), "_freight"));
        try (var files = Files.newDirectoryStream(journal.directory, "*.route")) {
            for (Path path : files) {
                var tag = Objects.requireNonNull(NbtIo.read(path));
                Route r = new Route(fileId(path), tag.getUUID("owner"), End.read(tag.getCompound("source")), End.read(tag.getCompound("target")));
                if (routes.putIfAbsent(r.source, r) != null || routes.putIfAbsent(r.target, r) != null) {
                    throw new IOException("Conflicting freight route: " + path);
                }
                byId.put(r.id, r);
            }
        }
        try (var files = Files.newDirectoryStream(journal.directory, "*.parcel")) {
            for (Path path : files) {
                var tag = Objects.requireNonNull(NbtIo.read(path));
                UUID epoch = tag.getUUID("session");
                UUID id = fileId(path);
                if (tag.getBoolean("outgoing") && journal.clean(epoch)) {
                    journal.remove(id, "parcel");
                    continue;
                }
                Parcel p = new Parcel(id, tag.getUUID("owner"), tag.getUUID("route"), tag.getCompound("stack"),
                    tag.getLong("sequence"), true);
                Route r = byId.get(p.route);
                if (r != null) {
                    r.backlog.add(p);
                    r.highestIssued = Math.max(r.highestIssued, p.sequence);
                }
                pending.put(p.id, p);
            }
        }
        for (Route route : byId.values()) {
            // Resolve numbered deliveries before assigning numbers to legacy records.
            var ordered = route.backlog.stream().sorted(Comparator
                .comparing((Parcel p) -> p.sequence == 0)
                .thenComparingLong(Parcel::sequence).thenComparing(Parcel::id)).toList();
            route.backlog.clear();
            route.backlog.addAll(ordered);
            route.cargo = route.backlog.poll();
        }
    }

    private static UUID fileId(Path p) { return UUID.fromString(p.getFileName().toString().split("\\.")[0]); }

    /** 仅在正常停服流程完成世界保存和关闭后调用。 */
    public void savedOnStop() {
        if (!normalStop || failed || !sessionUsed) {
            return;
        }
        awaitWrites();
        if (failed) {
            return;
        }
        try { journal.write(journal.session, "clean", new CompoundTag()); }
        catch (IOException e) { fail(e); }
    }
    private boolean normalStop;
    public void stopping() { normalStop = true; }

    void requestCheckpoint() { checkpointRequested = true; }

    private void checkpoint() {
        checkpointRequested = false;
        server.saveEverything(false, true, true);
    }

    /** Rotate before the full save. Transfers made during the save belong to the next epoch. */
    public @Nullable UUID beforeFullSave() {
        if (!sessionUsed || failed || !server.isSameThread()
                || cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.isParallelThread()) {
            return null;
        }
        UUID previous = journal.session;
        journal.session = UUID.randomUUID();
        sessionUsed = false;
        return previous;
    }

    public void afterFullSave(UUID previous) {
        CompletableFuture.runAsync(() -> {
            try {
                if (!failed) {
                    journal.write(previous, "clean", new CompoundTag());
                }
            } catch (IOException e) {
                fail(e);
            }
        }, writer).thenRunAsync(() -> {
            if (failed) {
                return;
            }
            try (var files = Files.newDirectoryStream(journal.directory, "*.parcel")) {
                for (Path path : files) {
                    var tag = NbtIo.read(path);
                    if (tag != null && tag.getBoolean("outgoing") && previous.equals(tag.getUUID("session"))) {
                        journal.remove(fileId(path), "parcel");
                    }
                }
            } catch (IOException e) {
                LogUtils.getLogger().warn("Deferred freight receipt cleanup to next startup.", e);
            }
        }, cleaner);
    }

    private void fail(Throwable e) {
        failed = true;
        LogUtils.getLogger().error("Freight storage failed. Terminal I/O is paused until restart.", e);
    }

    private void schedule(End end) {
        if (scheduled.add(end)) {
            updates.add(end);
        }
    }

    void online(TerminalEntity entity) {
        End end = entity.end();
        Route r = routes.get(end);
        if (r != null && !end.sender()) {
            synchronized (r) {
                r.arrived = false;
                r.highestIssued = Math.max(r.highestIssued, entity.inbox.sequence(r.id));
                online.put(end, entity);
            }
        } else {
            online.put(end, entity);
        }
        schedule(end);
    }

    void offline(TerminalEntity entity) { online.remove(entity.end(), entity); }

    void unload(ServerLevel level) {
        online.entrySet().removeIf(entry -> entry.getValue().getLevel() == level);
    }

    synchronized void destroyed(TerminalEntity entity) {
        End end = entity.end();
        offline(entity);
        selections.values().removeIf(selection -> selection.end.equals(end));
        Route r = routes.get(end);
        if (r != null) {
            synchronized (r) {
                if (!failed && r.cargo == null) {
                    unlink(r);
                }
            }
        }
    }

    private boolean permitted(End end, UUID actor) {
        var owner = factories.ownerOf(end.dimension());
        return owner.isPresent() ? factories.permits(true, end.dimension(), actor, "bind_terminal", false)
            : actor.equals(end.placer());
    }

    private String bindingDenial(End end) {
        return factories.ownerOf(end.dimension()).isPresent() ? "foreign_factory" : "denied";
    }

    private boolean valid(Route r) {
        boolean a = factories.ownerOf(r.source.dimension()).filter(r.owner::equals).isPresent();
        boolean b = factories.ownerOf(r.target.dimension()).filter(r.owner::equals).isPresent();
        return a != b && permitted(r.source, r.owner) && permitted(r.target, r.owner);
    }

    private String unlink(Route r) {
        try { journal.remove(r.id, "route"); }
        catch (IOException e) { fail(e); return "error"; }
        routes.remove(r.source, r); routes.remove(r.target, r); byId.remove(r.id, r);
        return "unlinked";
    }

    synchronized String useChain(ServerPlayer player, ItemStack chain, TerminalEntity entity) {
        if (failed) {
            return "error";
        }
        UUID actor = player.getUUID();
        End end = entity.end();
        if (online.get(end) != entity) {
            return "unavailable";
        }
        Route existing = routes.get(end);
        if (player.isShiftKeyDown() && existing != null) {
            synchronized (existing) {
                if (!actor.equals(existing.owner) && !player.hasPermissions(2)) {
                    return "denied";
                }
                if (existing.cargo != null) {
                    return "busy";
                }
                return unlink(existing);
            }
        }
        if (!permitted(end, actor)) {
            return bindingDenial(end);
        }
        if (existing != null) {
            return "bound";
        }
        var selected = selections.get(actor);
        var data = chain.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (selected == null || !data.hasUUID("freight_selection") || !selected.token.equals(data.getUUID("freight_selection"))
                || selected.end.equals(end) || player.isShiftKeyDown()) {
            var token = UUID.randomUUID();
            selections.put(actor, new Selection(token, end));
            CustomData.update(DataComponents.CUSTOM_DATA, chain, tag -> tag.putUUID("freight_selection", token));
            return "selected";
        }
        End first = selected.end;
        if (first.sender() == end.sender()) {
            return "direction";
        }
        if (routes.containsKey(first)) {
            return "bound";
        }
        var r = new Route(UUID.randomUUID(), actor, end.sender() ? end : first, end.sender() ? first : end);
        if (!permitted(first, actor)) {
            return bindingDenial(first);
        }
        if (!valid(r)) {
            return "factory";
        }
        try { journal.write(r.id, "route", r.save()); }
        catch (IOException e) { fail(e); return "error"; }
        byId.put(r.id, r); routes.put(r.source, r); routes.put(r.target, r);
        selections.remove(actor);
        CustomData.update(DataComponents.CUSTOM_DATA, chain, tag -> tag.remove("freight_selection"));
        return "linked";
    }

    @NotNull ItemStack insert(TerminalEntity entity, ItemStack stack, boolean simulate) {
        End end = entity.end();
        Route r = routes.get(end);
        if (r == null || !end.sender() || stack.isEmpty()) {
            return stack;
        }
        synchronized (r) {
            if (failed || routes.get(end) != r || online.get(end) != entity || !online.containsKey(r.target)
                    || r.cargo != null || (r.write != null && !r.write.isDone()) || !valid(r)) {
                return stack;
            }
            var receiver = online.get(r.target);
            if (receiver == null || FactoryHeatControl.blocksFreight(entity.getLevel())
                    || FactoryHeatControl.blocksFreight(receiver.getLevel())) {
                return stack;
            }
            int limit = stack.is(PACKAGES) ? 1 : Math.min(entity.getSlotLimit(0), stack.getMaxStackSize());
            int accepted = Math.min(stack.getCount(), limit);
            if (!simulate) {
                try {
                    long next = Math.incrementExact(r.highestIssued);
                    var p = new Parcel(UUID.randomUUID(), r.owner, r.id,
                        (CompoundTag)stack.copyWithCount(accepted).save(server.registryAccess()), next, false);
                    UUID epoch = journal.session;
                    journal.write(p.id, "parcel", p.save(epoch, false));
                    r.highestIssued = next;
                    sessionUsed = true;
                    r.cargo = p; r.arrived = false; pending.put(p.id, p);
                } catch (IOException | RuntimeException e) { fail(e); return stack; }
                pulse(end); schedule(r.target);
            }
            return stack.copyWithCount(stack.getCount() - accepted);
        }
    }

    @NotNull ItemStack extract(TerminalEntity entity, int count, boolean simulate) {
        End end = entity.end();
        Route r = routes.get(end);
        if (r == null || end.sender()) {
            return ItemStack.EMPTY;
        }
        synchronized (r) {
            if (failed || online.get(end) != entity || !r.arrived || r.cargo == null || !valid(r)) {
                return ItemStack.EMPTY;
            }
            ItemStack stock = ItemStack.parseOptional(server.registryAccess(), r.cargo.stack);
            if (stock.isEmpty()) {
                return ItemStack.EMPTY;
            }
            int taken = Math.min(count, entity.inbox.remaining());
            if (taken <= 0 || r.cargo.sequence != entity.inbox.sequence(r.id)) {
                return ItemStack.EMPTY;
            }
            ItemStack result = stock.copyWithCount(taken);
            if (!simulate) {
                entity.inbox.take(taken);
                entity.setChanged();
                if (entity.inbox.remaining() == 0) {
                    complete(r, r.cargo);
                }
                pulse(end);
            }
            return result;
        }
    }

    private CompletableFuture<Void> persist(Parcel p, boolean outgoing) {
        var tag = p.save(journal.session, outgoing);
        sessionUsed = true;
        return CompletableFuture.runAsync(() -> {
            try {
                journal.write(p.id, "parcel", tag);
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        }, writer).whenComplete((unused, error) -> {
            if (error != null) {
                fail(error);
            }
        });
    }

    private void awaitWrites() {
        CompletableFuture.runAsync(() -> {}, writer).join();
    }

    private void complete(Route r, Parcel p) {
        // The admission record remains recoverable until its output receipt is durable.
        r.write = persist(p, true);
        r.write.thenRun(() -> schedule(r.target));
        pending.remove(p.id);
        r.cargo = r.backlog.poll();
        r.arrived = false;
        schedule(r.target);
    }

    private void deliver(Route r, TerminalEntity receiver) {
        if (r.write != null) {
            if (!r.write.isDone() || r.write.isCompletedExceptionally()) {
                return;
            }
            r.write = null;
        }
        Parcel p = r.cargo;
        if (p == null || r.arrived || receiver == null) {
            return;
        }
        var inbox = receiver.inbox;
        long seen = inbox.sequence(r.id);
        if (p.sequence == 0) {
            long next = Math.incrementExact(Math.max(r.highestIssued, seen));
            r.highestIssued = next;
            var numbered = new Parcel(p.id, p.owner, p.route, p.stack, next, p.retry);
            r.cargo = numbered;
            pending.put(p.id, numbered);
            r.write = persist(numbered, false);
            r.write.thenRun(() -> schedule(r.target));
            return;
        }
        if (p.sequence < seen || (p.sequence == seen && inbox.remaining() == 0)) {
            complete(r, p);
            return;
        }
        if (p.sequence > seen) {
            int count = ItemStack.parseOptional(server.registryAccess(), p.stack).getCount();
            if (count == 0 || inbox.remaining() != 0) {
                return;
            }
            inbox.receive(r.id, p.sequence, count);
            receiver.setChanged();
        }
        r.arrived = true;
        pulse(r.target);
    }

    private void pulse(End end) { pulses.add(end); schedule(end); }

    /** 所有维度工作线程结束本轮更新后，才由协调器访问世界的方块状态。 */
    public void tick() {
        if (checkpointRequested && !failed) {
            checkpoint();
        }
        for (int i = 0; i < 128; i++) {
            End end = updates.poll();
            if (end == null) {
                return;
            }
            scheduled.remove(end);
            Route r = routes.get(end);
            if (r != null) {
                synchronized (r) {
                    if (!failed) {
                        deliver(r, online.get(r.target));
                    }
                }
            }
            if (pulses.remove(end)) {
                var terminal = online.get(end);
                if (terminal == null || terminal.isRemoved() || !(terminal.getLevel() instanceof ServerLevel level)) {
                    continue;
                }
                BlockPos pos = terminal.getBlockPos();
                var state = terminal.getBlockState();
                if (!state.getValue(BlockStateProperties.LIT)) {
                    level.setBlock(pos, state.setValue(BlockStateProperties.LIT, true), Block.UPDATE_CLIENTS);
                }
                level.scheduleTick(pos, state.getBlock(), 8);
            }
        }
    }

    boolean busy(TerminalEntity terminal) {
        Route r = routes.get(terminal.end());
        if (r == null) {
            return false;
        }
        synchronized (r) { return r.cargo != null; }
    }

    String status(TerminalEntity terminal) {
        if (failed) {
            return "error";
        }
        Route r = routes.get(terminal.end());
        if (r == null) {
            return "unbound";
        }
        synchronized (r) {
            if (!valid(r)) {
                return "permission_paused";
            }
            if (r.cargo != null) {
                return "busy";
            }
            if (!online.containsKey(r.source) || !online.containsKey(r.target)) {
                return "offline";
            }
            return "ready";
        }
    }

    List<net.minecraft.network.chat.Component> parcels(ServerPlayer actor, int page) {
        return pending.values().stream().filter(p -> actor.hasPermissions(2) || actor.getUUID().equals(p.owner))
            .sorted(Comparator.comparing(Parcel::id)).skip((page - 1L) * 8).limit(8).map(p -> {
                Route r = byId.get(p.route);
                String locations = r == null ? "" : location(r.source) + " → " + location(r.target);
                String state = r == null ? "orphan" : p.retry ? "retry" : "in_transit";
                return (net.minecraft.network.chat.Component) net.minecraft.network.chat.Component.translatable("dimparallel_factory.freight." + state)
                    .append("  " + p.id + "  " + p.stack.getString("id") + " ×" + (p.stack.contains("count") ? p.stack.getInt("count") : 1) + "  " + locations);
            }).toList();
    }

    private static String location(End e) {
        return e.dimension() + " (" + BlockPos.of(e.pos()).toShortString() + ")";
    }

    synchronized String recover(ServerPlayer player, UUID id, boolean acknowledge) {
        Parcel p = pending.get(id);
        if (p == null || !(player.getUUID().equals(p.owner) || player.hasPermissions(2))) {
            return "denied";
        }
        Route r = byId.get(p.route);
        synchronized (r == null ? this : r) {
            if (failed || pending.get(id) != p) {
                return "unavailable";
            }
            if (r != null) {
                return "auto_delivery";
            }
            if (!player.hasPermissions(2)) {
                return "denied";
            }
            if (!acknowledge && !player.getMainHandItem().isEmpty()) {
                return "empty_hand";
            }
            var item = ItemStack.parseOptional(server.registryAccess(), p.stack);
            if (!acknowledge && item.isEmpty()) {
                return "error";
            }
            try {
                journal.remove(p.id, "parcel");
            } catch (IOException e) {
                fail(e);
                return "error";
            }
            pending.remove(p.id);
            if (acknowledge) {
                return "acknowledged";
            }
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, item);
            return "recovered";
        }
    }
}
