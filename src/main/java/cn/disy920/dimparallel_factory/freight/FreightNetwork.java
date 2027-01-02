package cn.disy920.dimparallel_factory.freight;

import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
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
    private final FreightAdmissions admissions;
    private final BeltWriteBuffer beltWriter;
    private final Queue<Flight> flights = new ConcurrentLinkedQueue<>();
    // Written only by the receipt writer. Never scan the entire freight directory on a checkpoint.
    private volatile Epoch epoch;
    private Save prepared;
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
        @Nullable Hold hold;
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
    private record Parcel(UUID id, UUID owner, UUID route, CompoundTag stack, long sequence, boolean retry, UUID transport) {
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
            network.beltWriter.close();
            network.writer.close();
            network.cleaner.close();
            try {
                network.admissions.close();
            } catch (IOException e) {
                network.fail(e);
            }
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
        epoch = new Epoch(journal.session, new ArrayList<>());
        Set<UUID> legacy = new LinkedHashSet<>();
        try (var files = Files.newDirectoryStream(journal.directory, "*.parcel")) {
            for (Path path : files) {
                legacy.add(fileId(path));
            }
        }
        admissions = new FreightAdmissions(journal);
        beltWriter = new BeltWriteBuffer(admissions::admitWithdrawn);
        admissions.recover(byId::containsKey, legacy, entry -> restore(entry.id(), entry.tag()));
        Set<UUID> expired = new HashSet<>();
        Map<UUID, Boolean> clean = new HashMap<>();
        for (var id : legacy) {
            var tag = Objects.requireNonNull(NbtIo.read(journal.file(id, "parcel")));
            if (tag.getBoolean("outgoing") && clean.computeIfAbsent(tag.getUUID("session"), journal::clean)) {
                expired.add(id);
            } else {
                restore(id, tag);
            }
        }
        removeReceipts(expired);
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

    private void restore(UUID id, CompoundTag tag) throws IOException {
        Parcel p = new Parcel(id, tag.getUUID("owner"), tag.getUUID("route"), tag.getCompound("stack"),
            tag.getLong("sequence"), true, tag.contains(BeltDebits.SOURCE)
                    ? tag.getCompound(BeltDebits.SOURCE).getUUID("token") : null);
        if (pending.putIfAbsent(id, p) != null) {
            throw new IOException("Duplicate freight parcel " + id);
        }
        Route r = byId.get(p.route);
        if (r != null) {
            r.backlog.add(p);
            r.highestIssued = Math.max(r.highestIssued, p.sequence);
        }
    }

    private void removeReceipts(Collection<UUID> ids) throws IOException {
        if (!ids.isEmpty()) {
            for (UUID id : ids) {
                Files.deleteIfExists(journal.file(id, "parcel"));
            }
            // The durable epoch marker already excludes these receipts after a crash.
            FreightJournal.syncDirectory(journal.directory);
        }
    }

    private static UUID fileId(Path p) { return UUID.fromString(p.getFileName().toString().split("\\.")[0]); }

    /** 仅在正常停服流程完成世界保存和关闭后调用。 */
    public void savedOnStop() {
        if (!normalStop || failed) {
            return;
        }
        awaitWrites();
        if (failed) {
            return;
        }
        try {
            beltWriter.flush();
            admissions.exportOnStop();
            if (!epoch.receipts.isEmpty()) {
                journal.write(epoch.id, "clean", new CompoundTag());
            }
        } catch (IOException e) {
            fail(e);
        }
    }
    private volatile boolean normalStop;
    public void stopping() { normalStop = true; }

    void loadedBeltChunk(ServerLevel level, net.minecraft.world.level.chunk.ChunkAccess chunk, CompoundTag nbt) {
        if (!admissions.debits.empty()) {
            try {
                if (admissions.debits.reconcile(level.dimension().location().toString(), chunk.getPos(), nbt)) {
                    chunk.setUnsaved(true);
                }
            } catch (IOException ex) {
                fail(ex);
            }
        }
    }

    public void flushedOnStop() {
        if (normalStop && !failed && !admissions.debits.empty()) {
            try {
                admissions.debits.verify(server, admissions.debits.snapshot()).join();
            } catch (RuntimeException ex) {
                fail(ex);
            }
        }
    }

    void requestCheckpoint() { checkpointRequested = true; }

    private void checkpoint() {
        checkpointRequested = false;
        server.saveEverything(false, true, true);
    }

    private record Epoch(UUID id, List<UUID> receipts) {}
    private record Save(Epoch epoch, FreightAdmissions.Checkpoint checkpoint,
                        Map<BeltDebits.Location, Map<UUID, BeltDebits.Claim>> debits) {}

    /** Rotate before the full save. Transfers made during the save belong to the next epoch. */
    public @Nullable UUID beforeFullSave() {
        if (failed || !server.isSameThread() || (!sessionUsed && !admissions.changed() && admissions.debits.empty())
                || cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.isParallelThread()) {
            return null;
        }
        try {
            beltWriter.flush();
            prepared = new Save(epoch, admissions.seal(), admissions.debits.snapshot());
            epoch = new Epoch(UUID.randomUUID(), new ArrayList<>());
            sessionUsed = false;
            return prepared.epoch.id;
        } catch (IOException e) {
            fail(e);
            return null;
        }
    }

    public void afterFullSave(UUID previous) {
        Save save = prepared;
        if (save == null || !save.epoch.id.equals(previous)) {
            return;
        }
        prepared = null;
        var sources = admissions.debits.verify(server, save.debits);
        CompletableFuture.supplyAsync(() -> {
            if (!failed) {
                try {
                    sources.join();
                    admissions.commit(save.checkpoint);
                    if (!save.epoch.receipts.isEmpty()) {
                        journal.write(previous, "clean", new CompoundTag());
                        return List.copyOf(save.epoch.receipts);
                    }
                } catch (IOException | RuntimeException e) {
                    fail(e);
                }
            }
            return null;
        }, writer).thenAcceptAsync(ids -> {
            if (ids != null) {
                try {
                    removeReceipts(ids);
                } catch (IOException e) {
                    LogUtils.getLogger().warn("Deferred freight receipt cleanup to next startup.", e);
                }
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

    private static @Nullable String bindingDenial(FactoryService factories, End end, UUID actor) {
        if (factories.ownerOf(end.dimension()).isPresent()) {
            return factories.permits(true, end.dimension(), actor, "bind_terminal", false) ? null : "foreign_factory";
        }
        return actor.equals(end.placer()) ? null : "denied";
    }

    static @Nullable String routeDenial(FactoryService factories, UUID actor, End source, End target) {
        if (source.dimension().equals(target.dimension())) {
            return "same_dimension";
        }
        String denial = bindingDenial(factories, source, actor);
        return denial != null ? denial : bindingDenial(factories, target, actor);
    }

    private boolean valid(Route r) {
        return routeDenial(factories, r.owner, r.source, r.target) == null;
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
        String denial = bindingDenial(factories, end, actor);
        if (denial != null) {
            return denial;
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
        denial = routeDenial(factories, actor, r.source, r.target);
        if (denial != null) {
            return denial;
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
                    || r.cargo != null || r.hold != null || (r.write != null && !r.write.isDone()) || !valid(r)) {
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
                        (CompoundTag)stack.copyWithCount(accepted).save(server.registryAccess()), next, false, null);
                    var issued = epoch;
                    var tag = p.save(issued.id, false);
                    if (accepted == stack.getCount() && !normalStop) {
                        var source = FreightBelts.inspect(this, entity, stack);
                        if (source != null && source.stamp(tag)) {
                            var entry = new FreightFrames.Entry(p.id, tag);
                            var encoded = FreightFrames.encode(entry);
                            if (FreightFrames.fitsBatch(encoded)) {
                                boolean simple = DimParallelConfig.factoryTransferBufferItems > 0
                                        && stack.getMaxStackSize() == 64 && !stack.is(PACKAGES)
                                        && stack.getComponentsPatch().isEmpty();
                                var hold = new Hold(r, entity, receiver, source, p, issued, simple,
                                        new FreightAdmissions.Withdrawal(entry, encoded));
                                r.hold = hold;
                                FreightBelts.reserve(hold);
                                // Create sees a blocked end funnel and keeps its original stack.
                                // Never return a successful insertion for an in-memory hold.
                                return stack;
                            }
                            tag.remove(BeltDebits.SOURCE);
                        }
                    }
                    admissions.admit(p.id, tag);
                    r.highestIssued = next;
                    sessionUsed = true;
                    r.cargo = p; r.arrived = false; pending.put(p.id, p);
                } catch (IOException | RuntimeException e) { fail(e); return stack; }
                pulse(end); schedule(r.target);
            }
            return stack.copyWithCount(stack.getCount() - accepted);
        }
    }

    record Hold(Route route, TerminalEntity sender, TerminalEntity receiver, FreightBelts.Source source,
                Parcel parcel, Epoch issued, boolean simple, FreightAdmissions.Withdrawal withdrawal) {
        void release() {
            synchronized (route) {
                if (route.hold == this) {
                    route.hold = null;
                }
            }
        }
    }

    private record Flight(List<Hold> holds, CompletableFuture<Void> stored, CompletableFuture<Void> published) {}

    void flushBelts(List<Hold> offers) {
        if (failed || normalStop || get(server) != this) {
            return;
        }
        // Capability, world and policy calls can enter other mods. Finish them before
        // locking routes and do a final identity-only pass just before withdrawal.
        var candidates = new ArrayList<Hold>();
        for (var offer : offers) {
            if (offer.issued == epoch && online.get(offer.route.source) == offer.sender
                    && online.get(offer.route.target) == offer.receiver && offer.source.valid() && valid(offer.route)
                    && !FactoryHeatControl.blocksFreight(offer.sender.getLevel())
                    && !FactoryHeatControl.blocksFreight(offer.receiver.getLevel())) {
                candidates.add(offer);
            }
        }
        if (candidates.isEmpty()) {
            return;
        }
        var locks = candidates.stream().map(Hold::route).sorted(Comparator.comparing(r -> r.id)).toList();
        var sent = new ArrayList<Hold>();
        boolean buffered = commitBelts(locks, 0, candidates, sent);
        // No callbacks between two debits. Mark a buffered withdrawal on the owner now,
        // but publish its funnel effects only after the disk acknowledgement.
        for (var hold : sent) {
            if (buffered) { hold.source.markWithdrawn(); }
            else { hold.source.notifyTransfer(); }
        }
    }

    private boolean commitBelts(List<Route> locks, int index, List<Hold> candidates, List<Hold> sent) {
        if (index < locks.size()) {
            synchronized (locks.get(index)) {
                return commitBelts(locks, index + 1, candidates, sent);
            }
        }
        if (failed || normalStop || get(server) != this) {
            return false;
        }
        var rows = new ArrayList<FreightAdmissions.Withdrawal>();
        var transports = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        for (var h : candidates) {
            var r = h.route;
            if (r.hold == h && h.issued == epoch && r.cargo == null
                    && routes.get(r.source) == r && routes.get(r.target) == r
                    && online.get(r.source) == h.sender && online.get(r.target) == h.receiver
                    && r.highestIssued == h.parcel.sequence - 1 && h.source.unchanged()
                    && transports.add(h.source.identity())) {
                rows.add(h.withdrawal);
                sent.add(h);
            }
        }
        if (sent.isEmpty()) {
            return false;
        }
        for (var h : sent) {
            h.source.withdraw();
        }
        CompletableFuture<Void> stored = null;
        try {
            int limit = DimParallelConfig.factoryTransferBufferItems;
            if (limit > 0 && sent.stream().allMatch(Hold::simple)) {
                stored = beltWriter.offer(rows, limit);
            }
            if (stored == null) { admissions.admitWithdrawn(rows); }
        } catch (IOException | RuntimeException error) {
            for (var h : sent) {
                h.source.undo();
            }
            sent.clear();
            fail(error);
            return false;
        }
        sessionUsed = true;
        var gate = stored == null ? null : new CompletableFuture<Void>();
        for (var h : sent) {
            var r = h.route;
            r.highestIssued = h.parcel.sequence;
            r.cargo = h.parcel;
            r.arrived = false;
            r.hold = null;
            r.write = gate;
            if (gate == null) {
                pending.put(h.parcel.id, h.parcel);
                pulse(r.source);
                schedule(r.target);
            }
        }
        if (stored != null) {
            flights.add(new Flight(List.copyOf(sent), stored, gate));
        }
        return stored != null;
    }

    private boolean collectBelts() {
        boolean published = false;
        for (int i = flights.size(); i > 0 && !failed; i--) {
            var flight = flights.remove();
            if (!flight.stored.isDone() || (!flight.stored.isCompletedExceptionally()
                    && flight.holds.stream().anyMatch(h -> busyWorld(h.sender)))) {
                flights.add(flight);
                continue;
            }
            try {
                flight.stored.join();
            } catch (CompletionException error) {
                // A failed force can have reached disk. Never recreate an already withdrawn stack.
                flight.published.completeExceptionally(error);
                fail(error);
                return false;
            }
            for (var h : flight.holds) { pending.put(h.parcel.id, h.parcel); }
            flight.published.complete(null);
            published = true;
            for (var h : flight.holds) {
                pulse(h.route.source);
                schedule(h.route.target);
                if (h.sender.getLevel() instanceof ServerLevel level && server.getLevel(level.dimension()) == level) {
                    h.source.notifyTransfer();
                }
            }
        }
        return published;
    }

    /** A write completed during the server's sleep can reach the next tick's machines on time. */
    void beforeTick() {
        if (!flights.isEmpty() && collectBelts()) { runUpdates(); }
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
        var issued = epoch;
        var tag = p.save(issued.id, outgoing);
        sessionUsed = true;
        return CompletableFuture.runAsync(() -> {
            try {
                journal.write(p.id, "parcel", tag);
                if (outgoing) {
                    issued.receipts.add(p.id);
                }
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
        // Logged parcels remain recoverable in their segment until a successful full save.
        if (!admissions.complete(p.id)) {
            r.write = persist(p, true);
            r.write.thenRun(() -> schedule(r.target));
        }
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
            var numbered = new Parcel(p.id, p.owner, p.route, p.stack, next, p.retry, p.transport);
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

    private static boolean busyWorld(TerminalEntity terminal) {
        return terminal != null && terminal.getLevel() instanceof ServerLevel level && IndependentFactories.deferWhileBusy(level);
    }

    private boolean checkedSavedBelts;

    /** 忙碌的收货端保留原来的在途货物，等它交还维度后再入库。 */
    public void tick() {
        collectBelts();
        if (!checkedSavedBelts) {
            checkedSavedBelts = true;
            if (!admissions.debits.empty()) {
                admissions.debits.verify(server, admissions.debits.snapshot()).exceptionally(error -> {
                    fail(error);
                    return null;
                });
            }
        }
        if (checkpointRequested && !failed) {
            checkpoint();
        }
        runUpdates();
    }

    private void runUpdates() {
        List<End> retry = null;
        for (int i = 0; i < 128; i++) {
            End end = updates.poll();
            if (end == null) {
                break;
            }
            Route r = routes.get(end);
            if (busyWorld(online.get(end))) {
                if (retry == null) {
                    retry = new ArrayList<>();
                }
                retry.add(end);
                continue;
            }
            scheduled.remove(end);
            // The receiver has its own scheduled update. A pulse at the sender never needs
            // both worlds idle at once, even when their simulation windows alternate.
            if (r != null && !end.sender()) {
                synchronized (r) {
                    if (!failed) {
                        if (r.cargo != null && admissions.debits.blocked(r.cargo.transport)) {
                            if (retry == null) {
                                retry = new ArrayList<>();
                            }
                            if (scheduled.add(end)) {
                                retry.add(end);
                            }
                        } else {
                            deliver(r, online.get(r.target));
                        }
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
        if (retry != null) {
            updates.addAll(retry);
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
