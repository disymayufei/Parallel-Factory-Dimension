package cn.disy920.dimparallel_factory.logistics;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryLevelData;
import cn.disy920.dimparallel_factory.freight.CreateOrderJournal;
import com.mojang.logging.LogUtils;
import com.simibubi.create.content.logistics.BigItemStack;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.content.logistics.packager.InventorySummary;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour.RequestType;
import com.simibubi.create.content.logistics.packagerLink.LogisticsManager;
import com.simibubi.create.content.logistics.stockTicker.PackageOrderWithCrafts;
import com.simibubi.create.content.logistics.stockTicker.StockCheckingBlockEntity;
import com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterBlockEntity;
import com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterEffectPacket;
import net.createmod.catnip.platform.CatnipServices;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class CreateOrders {
    private static volatile OrderIO io;
    private static final Set<String> blockedGauges = new HashSet<>();
    private record GaugePermit(UUID id, CompoundTag request, int expires) {}
    private static final Map<String, GaugePermit> permits = new HashMap<>();
    private static int preparingGauges;
    private static final ArrayDeque<OrderCheckpoint> checkpoints = new ArrayDeque<>();
    private static final Map<UUID, Footprint> withdrawals = new HashMap<>();
    private static final int MAX_WITHDRAWALS = 64;
    private static final Map<UUID, CompoundTag> activeData = new HashMap<>();
    private static volatile boolean storageFailed;
    private static final List<Packed> completedOrders = new ArrayList<>();
    private static final Map<UUID,Integer> refreshUntil = new HashMap<>();
    private static final Set<UUID> requestedSnapshots = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final Set<UUID> pendingRefresh = new HashSet<>();
    private static final ArrayDeque<CompoundTag> deviceResults = new ArrayDeque<>();
    private static volatile Map<UUID, InventorySummary> snapshots = Map.of();

    @SubscribeEvent
    public void start(ServerStartedEvent event) throws IOException {
        if (DimensionTickCoordinator.serverFeaturesEnabled()) {
            var recovered = new CreateOrderJournal(event.getServer().getWorldPath(LevelResource.ROOT)
                .resolve("data/dimparallel_factory_create_orders"),
                cn.disy920.dimparallel_factory.config.DimParallelConfig.factoryRedstoneMemoryOrders);
            blockedGauges.addAll(recovered.blockedGauges());
            for (var record : recovered.pendingCheckpoints()) {
                var footprint = new Footprint();
                footprint.opaque = record.getCompound("contents").getBoolean("untrackedInputs");
                for (var tag : record.getCompound("contents").getList("witnesses", Tag.TAG_COMPOUND)) {
                    var witness = (CompoundTag)tag;
                    footprint.add(witness.getString("level"), witness.getLong("pos"));
                }
                withdrawals.put(record.getUUID("id"), footprint);
            }
            io = new OrderIO(recovered);
        }
    }

    @SubscribeEvent
    public void stopped(ServerStoppedEvent event) {
        var writer = io;
        io = null;
        if (writer != null) { writer.close(); }
        blockedGauges.clear();
        permits.clear();
        preparingGauges = 0;
        activeData.clear();
        checkpoints.clear();
        withdrawals.clear();
        storageFailed = false;
        refreshUntil.clear();
        completedOrders.clear();
        PackingInbox.clear();
        GaugeOrders.clear();
        snapshots = Map.of();
        requestedSnapshots.clear();
        pendingRefresh.clear();
        deviceResults.clear();
    }

    public static boolean active() { return io != null; }
    public static boolean processing() { return active() && !storageFailed; }

    private static InventorySummary copy(InventorySummary src) {
        var result = new InventorySummary();
        result.contributingLinks = src.contributingLinks;
        for (BigItemStack stack : src.getStacks()) {
            result.add(stack.stack.copy(), stack.count);
        }
        return result;
    }

    public static InventorySummary workerSnapshot(UUID network) {
        return copy(publishedStock(network));
    }

    /** Standard item gauges only read the item map and counts from this published copy. */
    public static InventorySummary publishedStock(UUID network) {
        requestedSnapshots.add(network);
        return snapshots.getOrDefault(network, InventorySummary.EMPTY);
    }

    public static boolean submit(StockCheckingBlockEntity ticker, PackageOrderWithCrafts order, String address, ServerPlayer player) {
        var level = (ServerLevel)ticker.getLevel();
        if (level == null || order.isEmpty()) {
            return false;
        }
        var writer = io;
        if (writer == null || storageFailed) {
            if (player != null) { player.sendSystemMessage(Component.literal("订单存储暂停，请联系管理员。")); }
            return false;
        }
        var data = new CompoundTag();
        if (ticker instanceof RedstoneRequesterBlockEntity requester) {
            data.putBoolean("redstone", true);
            data.putBoolean("requireAll", !requester.allowPartialRequests);
        }
        if (player != null) {
            data.putUUID("owner", player.getUUID());
        }
        data.putUUID("network", ticker.behaviour.freqId);
        data.putString("level", level.dimension().location().toString());
        data.putLong("pos", ticker.getBlockPos().asLong());
        data.putString("address", address);
        try {
            data.put("request", PackageOrderWithCrafts.CODEC.encodeStart(level.registryAccess().createSerializationContext(NbtOps.INSTANCE), order).getOrThrow());
            boolean queued = writer.enqueueOrder(data, record -> {
                if (record.hasUUID("owner")) {
                    var online = level.getServer().getPlayerList().getPlayer(record.getUUID("owner"));
                    if (online != null) { online.sendSystemMessage(message(record)); }
                }
            });
            if (!queued && player != null) {
                player.sendSystemMessage(Component.literal("物流订单队列已满或存盘繁忙，请稍后重试。"));
            }
            return queued;
        } catch (RuntimeException error) {
            LogUtils.getLogger().error("Could not accept Create logistics order", error);
            if (player != null) {
                player.sendSystemMessage(Component.literal("订单存储异常，请先用 /factoryorders 核对订单。"));
            }
            return false;
        }
    }

    static boolean blockedGauge(String key) {
        return storageFailed || (blockedGauges.contains(key) && !permits.containsKey(key));
    }

    static UUID beginGauge(ServerLevel level, BlockPos pos, CompoundTag data, Set<PackagerBlockEntity> suppliers) {
        var server = level.getServer();
        String key = data.getString("gauge");
        var permit = permits.get(key);
        if (permit != null) {
            if (permit.request.equals(data)) {
                if (!reserve(permit.id, level, pos, suppliers)) { return null; }
                permits.remove(key);
                return permit.id;
            }
            permits.remove(key);
            finish(server, permit.id, "closed", "仪表配方已改变，未扣货", null);
            return null;
        }
        if (!blockedGauges.add(key)) { return null; }
        if (io.busy() || preparingGauges + permits.size() >= 32) {
            blockedGauges.remove(key);
            return null;
        }
        preparingGauges++;
        var request = data.copy();
        io.shipment(j -> j.beginGauge(request), id -> {
            preparingGauges--;
            activeData.put(id, request);
            permits.put(key, new GaugePermit(id, request, server.getTickCount() + 1200));
        });
        return null;
    }

    static void suspend(Exception error) {
        storageFailed = true;
        LogUtils.getLogger().error("Create order storage suspended until restart", error);
    }

    static void gaugeReview(MinecraftServer server, UUID id, InventorySummary actual) {
        var counts = new CompoundTag();
        counts.put("items", InventorySummary.CODEC.encodeStart(server.registryAccess().createSerializationContext(NbtOps.INSTANCE), actual).getOrThrow());
        finish(server, id, "review", "仪表配料实际出包量与计划不一致", counts);
    }

    static void gaugePacked(MinecraftServer server, UUID id, Set<PackagerBlockEntity> packagers, boolean full, InventorySummary actual) {
        var counts = new CompoundTag();
        counts.put("items", InventorySummary.CODEC.encodeStart(server.registryAccess().createSerializationContext(NbtOps.INSTANCE), actual).getOrThrow());
        completedOrders.add(new Packed(id, packagers, full ? "packed" : "partial", "已打包物品数量 " + actual.getTotalCount(), counts));
    }

    private static Component message(CompoundTag record) {
        String status = switch (record.getString("state")) {
            case "queued" -> "已受理，等待可用的库存网络";
            case "packing", "checkpoint" -> storageFailed ? "待核对 · 存储异常" : "正在打包，等待存盘核实";
            case "review" -> "待核对 · " + record.getString("detail");
            case "closed" -> "管理员已核对并结单 · " + record.getString("detail");
            case "short" -> "未出包 · " + record.getString("detail");
            case "packed" -> "已打包并存盘 · " + record.getString("detail");
            case "partial" -> "部分打包并存盘 · " + record.getString("detail");
            default -> throw new IllegalStateException("Unknown order status");
        };
        return Component.literal("物流订单 " + record.getUUID("id") + "｜" + status);
    }

    @SubscribeEvent
    public void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("factoryorders").executes(ctx -> {
            var p = ctx.getSource().getPlayerOrException();
            if (!active() || io.busy()) { return 0; }
            io.submit(j -> j.recent(p.getUUID(), false), recent -> {
                if (recent.isEmpty()) { p.sendSystemMessage(Component.literal("暂无物流订单。")); }
                recent.forEach(order -> p.sendSystemMessage(message(order)));
            });
            return 1;
        }).then(Commands.literal("queue").requires(src -> src.hasPermission(2)).executes(ctx -> {
            var writer = io;
            if (writer == null) { return 0; }
            var source = ctx.getSource();
            var server = source.getServer();
            Runnable show = () -> {
                if (io != writer) { return; }
                if (storageFailed) { source.sendFailure(Component.literal("订单存储已暂停，以下为暂停时的队列。")); }
                for (var line : writer.dispatch.summary()) {
                    source.sendSuccess(() -> Component.literal(line), false);
                }
            };
            // Command blocks can run on a level worker which reports isSameThread() as true.
            if (Thread.currentThread() == server.getRunningThread()) { show.run(); }
            else { server.tell(new net.minecraft.server.TickTask(server.getTickCount(), show)); }
            return 1;
        })).then(Commands.literal("review").requires(src -> src.hasPermission(2)).executes(ctx -> {
            if (!active() || io.busy()) { return 0; }
            io.submit(j -> j.recent(null, true), records -> {
                records.forEach(order -> ctx.getSource().sendSuccess(() -> message(order), false));
            });
            return 1;
        })).then(Commands.literal("resolve").requires(src -> src.hasPermission(2))
            .then(Commands.argument("order", net.minecraft.commands.arguments.UuidArgument.uuid())
            .then(Commands.argument("note", com.mojang.brigadier.arguments.StringArgumentType.greedyString()).executes(ctx -> {
                if (!processing() || io.busy()) { return 0; }
                var id = net.minecraft.commands.arguments.UuidArgument.getUuid(ctx, "order");
                String detail = ctx.getSource().getTextName() + " · "
                    + com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "note");
                io.submit(j -> {
                    var record = j.get(id);
                    if (record == null || !record.getString("state").equals("review")) { return null; }
                    j.transition(id, "closed", detail, null);
                    return j.get(id);
                }, record -> {
                    if (record == null) {
                        ctx.getSource().sendFailure(Component.literal("只能结清待核对订单。"));
                        return;
                    }
                    notifyResult(ctx.getSource().getServer(), record);
                    ctx.getSource().sendSuccess(() -> message(record), true);
                });
                return 1;
            })))).then(Commands.argument("id", net.minecraft.commands.arguments.UuidArgument.uuid()).executes(ctx -> {
            if (!active() || io.busy()) { return 0; }
            var src = ctx.getSource();
            UUID lookup = net.minecraft.commands.arguments.UuidArgument.getUuid(ctx, "id");
            var reader = src.getEntity() instanceof ServerPlayer p ? p.getUUID() : null;
            io.submit(j -> j.get(lookup), order -> {
                if (order == null || (!src.hasPermission(2) && !(order.hasUUID("owner") && order.getUUID("owner").equals(reader)))) {
                    src.sendFailure(Component.literal("未找到可查看的订单。"));
                    return;
                }
                src.sendSuccess(() -> message(order), false);
                var pos = BlockPos.of(order.getLong("pos"));
                src.sendSuccess(() -> Component.literal("终端 " + order.getString("level") + " " + pos.toShortString() + " · 地址 " + order.getString("address")), false);
                var ops = src.getServer().registryAccess().createSerializationContext(NbtOps.INSTANCE);
                if (order.contains("request")) {
                    var request = PackageOrderWithCrafts.CODEC.parse(ops, order.get("request")).getOrThrow();
                    request.stacks().forEach(item -> src.sendSuccess(() -> item.stack.getHoverName().copy().append(" × " + item.count), false));
                }
                for (var input : order.getList("inputs", Tag.TAG_COMPOUND)) {
                    var ingredient = (CompoundTag)input;
                    PackageOrderWithCrafts.CODEC.parse(ops, ingredient.get("order")).getOrThrow().stacks()
                        .forEach(item -> src.sendSuccess(() -> item.stack.getHoverName().copy().append(" × " + item.count), false));
                }
            });
            return 1;
        })));
    }

    static void finish(MinecraftServer server, UUID id, String state, String detail, CompoundTag counts) {
        var savedCounts = counts == null ? null : counts.copy();
        io.shipment(j -> {
            j.transition(id, state, detail, savedCounts);
            return j.get(id);
        }, record -> {
            withdrawals.remove(id);
            activeData.remove(id);
            if (record.contains("gauge")) {
                blockedGauges.remove(record.getString("gauge"));
                GaugeOrders.completed(id, state);
            }
            notifyResult(server, record);
        });
    }

    private static void notifyResult(MinecraftServer server, CompoundTag record) {
        io.dispatch.finished(record.getUUID("id"));
        if (record.getBoolean("redstone")) {
            updateDevice(server, record);
        }
        if (record.hasUUID("owner")) {
            var player = server.getPlayerList().getPlayer(record.getUUID("owner"));
            if (player != null) { player.sendSystemMessage(message(record)); }
        }
    }

    private static void updateDevice(MinecraftServer server, CompoundTag record) {
        var level = readLevel(server, record);
        if (level != null && IndependentFactories.deferWhileBusy(level)) {
            deviceResults.addLast(record);
            return;
        }
        var pos = BlockPos.of(record.getLong("pos"));
        if (level != null && level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof RedstoneRequesterBlockEntity device
                && device.behaviour.freqId.equals(record.getUUID("network"))) {
            String state = record.getString("state");
            boolean success = state.equals("packed") || state.equals("partial") && !record.getBoolean("requireAll");
            device.lastRequestSucceeded = success;
            device.notifyUpdate();
            CatnipServices.NETWORK.sendToClientsAround(level, pos, 32, new RedstoneRequesterEffectPacket(pos, success));
        }
    }

    private record Forwarded(com.simibubi.create.content.logistics.packager.PackagingRequest request, int before) {}

    static record Output(ItemStack held, int queueSize, List<Forwarded> forwarding) {
        private static final boolean HAS_RESOURCE_PACKAGES = net.neoforged.fml.ModList.get().getModContainerById("fluidlogistics")
            .map(mod -> mod.getModInfo().getVersion().compareTo(new org.apache.maven.artifact.versioning.DefaultArtifactVersion("1.3.2")) >= 0)
            .orElse(false);
        Output(PackagerBlockEntity p, Collection<com.simibubi.create.content.logistics.packager.PackagingRequest> requests) {
            this(p.heldBox, p.queuedExitingPackages.size(), requests.stream().filter(r -> r.item().getItem() instanceof PackageItem)
                .map(r -> new Forwarded(r, r.getCount())).toList());
        }
        void countNew(PackagerBlockEntity p, InventorySummary counts) {
            var forwarded = new ArrayList<BigItemStack>();
            for (var entry : forwarding) {
                int used = entry.before - entry.request.getCount();
                if (used > 0) { forwarded.add(new BigItemStack(entry.request.item(), used)); }
            }
            if (held != p.heldBox && !p.heldBox.isEmpty()) { countBox(p.heldBox, 1, counts, forwarded); }
            for (int i = queueSize; i < p.queuedExitingPackages.size(); i++) {
                var stack = p.queuedExitingPackages.get(i);
                countBox(stack.stack, stack.count, counts, forwarded);
            }
        }
        private static void countBox(ItemStack box, int multiplier, InventorySummary counts, List<BigItemStack> forwarded) {
            // Create readdresses a requested pre-packed parcel and puts that parcel directly on the tray.
            for (var original : forwarded) {
                if (original.count > 0 && box.is(original.stack.getItem()) && Objects.equals(
                        box.get(com.simibubi.create.AllDataComponents.PACKAGE_CONTENTS), original.stack.get(com.simibubi.create.AllDataComponents.PACKAGE_CONTENTS))) {
                    int amount = Math.min(multiplier, original.count);
                    counts.add(original.stack, amount);
                    original.count -= amount;
                    multiplier -= amount;
                    if (multiplier == 0) { return; }
                }
            }
            if (HAS_RESOURCE_PACKAGES) {
                ResourcePackageContents.count(box, multiplier, counts);
                return;
            }
            var contents = PackageItem.getContents(box);
            for (int i = 0; i < contents.getSlots(); i++) {
                var stack = contents.getStackInSlot(i);
                if (!stack.isEmpty()) { counts.add(stack, Math.multiplyExact(stack.getCount(), multiplier)); }
            }
        }
    }

    private record Packed(UUID id, Set<PackagerBlockEntity> packagers, String state, String detail, CompoundTag counts) {}

    private static Packed process(MinecraftServer server, UUID id) throws IOException {
        var data = activeData.get(id);
        if (data.getString("state").equals("checkpoint")) {
            verifyCheckpoint(server, id, data.getCompound("contents"), true);
            return null;
        }
        UUID network = data.getUUID("network");
        var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(data.getString("level"))));
        if (level != null && IndependentFactories.deferNetwork(network, level)) {
            defer(id, OrderDispatch.Delay.WORLD);
            return null;
        }
        var pos = BlockPos.of(data.getLong("pos"));
        if (level == null || !level.hasChunkAt(pos)) {
            defer(id);
            return null;
        }
        if (!(level.getBlockEntity(pos) instanceof StockCheckingBlockEntity ticker) || !network.equals(ticker.behaviour.freqId)
                || (ticker instanceof RedstoneRequesterBlockEntity) != data.getBoolean("redstone")) {
            finish(server, id, "review", "原终端已拆除或更换网络", null);
            return null;
        }
        var visible = LogisticallyLinkedBehaviour.getAllPresent(network, true);
        // Create's lazyTick also advertises consumers, including the requester itself.
        // A network with just these entries cannot supply anything yet.
        if (data.getBoolean("redstone") && IndependentFactories.enabled() && data.getString("state").equals("queued")
                && level.getLevelData() instanceof FactoryLevelData factory && factory.starting(server.getTickCount())
                && visible.stream().allMatch(link -> link.blockEntity instanceof StockCheckingBlockEntity)) {
            // Keep the durable ID without reserving or extracting any stock.
            defer(id, OrderDispatch.Delay.STARTUP);
            return null;
        }
        if (visible.isEmpty()) {
            if (data.getBoolean("redstone")) {
                finish(server, id, "short", "当前没有可用供货端", null);
            } else {
                defer(id);
            }
            return null;
        }
        var ops = server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var order = PackageOrderWithCrafts.CODEC.parse(ops, data.get("request")).getOrThrow();
        var requested = new InventorySummary();
        requested.addAllBigItemStacks(order.stacks());
        var plans = CreatePacking.plan(network, order, null, data.getString("address"));
        if (plans.keySet().stream().anyMatch(p -> p.isTooBusyFor(data.getBoolean("redstone") ? RequestType.REDSTONE : RequestType.PLAYER))) {
            defer(id);
            return null;
        }
        var planned = new InventorySummary();
        plans.values().forEach(r -> planned.add(r.item(), r.getCount()));
        if (plans.isEmpty() || (data.getBoolean("requireAll")
                && requested.getStacks().stream().anyMatch(r -> planned.getCountOf(r.stack) < r.count))) {
            LogisticsManager.SUMMARIES.invalidate(network);
            LogisticsManager.ACCURATE_SUMMARIES.invalidate(network);
            requestedSnapshots.add(network);
            finish(server, id, "short", "当前库存不足", null);
            return null;
        }
        var packagers = Set.copyOf(plans.keySet());
        if (!data.getString("state").equals("packing")) {
            // Claim the actual input set before fencing. Two requesters can target the same
            // last free package slot. Only its owner may enter packing while the write is pending.
            if (!reserve(id, null, null, packagers)) {
                defer(id);
                return null;
            }
            io.shipment(j -> {
                j.transition(id, "packing", "", null);
                return j.get(id);
            }, durable -> {
                activeData.put(id, durable);
                executePlayer(server, id);
            });
            return null;
        }
        // The plan may have changed during the asynchronous fence. Replace our own claim
        // on the coordinator, before publishing any job or calling into a supplier.
        withdrawals.remove(id);
        if (!reserve(id, null, null, packagers)) {
            defer(id);
            return null;
        }
        var type = data.getBoolean("redstone") ? RequestType.REDSTONE : RequestType.PLAYER;
        if (PackingInbox.offer(network, plans, null, type, result -> {
            if (!result.attempted()) {
                defer(id);
                return;
            }
            if (result.error() != null) {
                LogUtils.getLogger().error("Create supplier failed for order {}", id, result.error());
                finish(server, id, "review", "供货打包时异常，请核对库存和包裹", null);
                return;
            }
            var completed = playerResult(server, id, network, requested, result.counts(), packagers);
            if (completed != null) { completedOrders.add(completed); }
        })) { return null; }
        return playerResult(server, id, network, requested, CreatePacking.perform(plans), packagers);
    }

    private static Packed playerResult(MinecraftServer server, UUID id, UUID network, InventorySummary requested,
            InventorySummary counts, Set<PackagerBlockEntity> packagers) {
        LogisticsManager.SUMMARIES.invalidate(network);
        LogisticsManager.ACCURATE_SUMMARIES.invalidate(network);
        requestedSnapshots.add(network);
        if (counts.isEmpty()) {
            finish(server, id, "review", "打包机未产生可核实的包裹", null);
            return null;
        }
        var savedCounts = new CompoundTag();
        savedCounts.put("items", InventorySummary.CODEC.encodeStart(server.registryAccess().createSerializationContext(NbtOps.INSTANCE), counts).getOrThrow());
        boolean full = true;
        var detail = new StringJoiner("、");
        for (var expected : requested.getStacks()) {
            int got = counts.getCountOf(expected.stack);
            full &= got == expected.count;
            detail.add(expected.stack.getHoverName().getString() + " " + got + "/" + expected.count);
        }
        return new Packed(id, packagers, full ? "packed" : "partial", detail.toString(), savedCounts);
    }

    /** One marker slot per block entity. Unknown inventory handlers can alias other suppliers. */
    private static final class Footprint {
        final Map<String, Set<Long>> blocks = new HashMap<>();
        final Map<PackagerBlockEntity, Source> sources = new HashMap<>();
        boolean opaque;

        void add(String level, long pos) {
            blocks.computeIfAbsent(level, ignored -> new HashSet<>()).add(pos);
        }

        boolean overlaps(Footprint other) {
            if (opaque && other.opaque) { return true; }
            for (var entry : blocks.entrySet()) {
                var theirs = other.blocks.get(entry.getKey());
                if (theirs != null && (opaque || other.opaque || !Collections.disjoint(entry.getValue(), theirs))) { return true; }
            }
            return false;
        }
    }

    record Source(net.createmod.catnip.math.BlockFace face, net.minecraft.world.level.block.entity.BlockEntity connected,
                  List<net.minecraft.world.level.block.entity.BlockEntity> inputs,
                  net.neoforged.neoforge.items.IItemHandler networkHandler) {
        static Source capture(PackagerBlockEntity packager, ServerLevel level) {
            var face = packager.targetInventory.getTarget();
            var connected = face != null && level.hasChunkAt(face.getConnectedPos()) ? level.getBlockEntity(face.getConnectedPos()) : null;
            var handler = packager.targetInventory.getInventory();
            if (FxntOrderInputs.recognizes(handler)) {
                return new Source(face, connected, FxntOrderInputs.capture(level, connected, handler), handler);
            }
            return new Source(face, connected, localInputs(packager, level, handler), null);
        }
        boolean matches(PackagerBlockEntity packager) {
            var now = capture(packager, (ServerLevel)packager.getLevel());
            return networkHandler == now.networkHandler && equals(now);
        }
    }

    static Source reservedSource(PackagerBlockEntity packager) {
        for (var footprint : withdrawals.values()) {
            var source = footprint.sources.get(packager);
            if (source != null) { return source; }
        }
        throw new IllegalStateException("No reservation for packager " + packager.getBlockPos());
    }

    private static boolean reserve(UUID id, ServerLevel gauge, BlockPos pos, Set<PackagerBlockEntity> suppliers) {
        // Recovered markers protect only overlapping inventories. Offline checkpoints must not
        // consume every live packing slot before any suppliers have even been loaded.
        if (withdrawals.size() >= MAX_WITHDRAWALS
                && withdrawals.values().stream().filter(w -> !w.sources.isEmpty()).count() >= MAX_WITHDRAWALS) {
            return false;
        }
        var footprint = new Footprint();
        if (gauge != null) { footprint.add(gauge.dimension().location().toString(), pos.asLong()); }
        for (var packager : suppliers) {
            var level = (ServerLevel)packager.getLevel();
            var dimension = level.dimension().location().toString();
            footprint.add(dimension, packager.getBlockPos().asLong());
            var source = Source.capture(packager, level);
            if (source.networkHandler != null && source.inputs.isEmpty()) { return false; }
            footprint.sources.put(packager, source);
            footprint.opaque |= source.inputs.isEmpty();
            for (var input : source.inputs) { footprint.add(dimension, input.getBlockPos().asLong()); }
        }
        if (withdrawals.values().stream().anyMatch(footprint::overlaps)) { return false; }
        withdrawals.put(id, footprint);
        return true;
    }

    private record SaveTarget(ServerLevel level, BlockPos pos, UUID marker) {
        SaveTarget(net.minecraft.world.level.block.entity.BlockEntity block, UUID marker) {
            this((ServerLevel)block.getLevel(), block.getBlockPos(), marker);
            block.getPersistentData().putUUID(OrderWitnesses.MARKER, marker);
            block.setChanged();
        }

        CompoundTag witness() {
            var data = new CompoundTag();
            data.putString("level", level.dimension().location().toString());
            data.putLong("pos", pos.asLong());
            data.putUUID("marker", marker);
            return data;
        }
    }

    private static List<net.minecraft.world.level.block.entity.BlockEntity> localInputs(PackagerBlockEntity packager,
            ServerLevel level, net.neoforged.neoforge.items.IItemHandler handler) {
        if (handler instanceof net.neoforged.neoforge.items.wrapper.InvWrapper wrapper) {
            if (wrapper.getInv() instanceof net.minecraft.world.level.block.entity.BlockEntity block
                    && block.getLevel() == level && (block.getClass() == net.minecraft.world.level.block.entity.ChestBlockEntity.class
                    || block.getClass() == net.minecraft.world.level.block.entity.BarrelBlockEntity.class)) {
                return List.of(block);
            }
            if (wrapper.getInv() instanceof cn.disy920.dimparallel_factory.mixin.CreateOrderDoubleChestAccessor pair
                    && pair.dimparallel_factory$first() instanceof net.minecraft.world.level.block.entity.ChestBlockEntity first
                    && pair.dimparallel_factory$second() instanceof net.minecraft.world.level.block.entity.ChestBlockEntity second
                    && first.getLevel() == level && second.getLevel() == level) {
                return List.of(first, second);
            }
        }
        if (handler != null && handler.getClass().getName().equals("net.fxnt.fxntstorage.simple_storage.SimpleStorageBoxEntity$2")) {
            var face = packager.targetInventory.getTarget();
            if (face != null && level.hasChunkAt(face.getConnectedPos())) {
                var box = level.getBlockEntity(face.getConnectedPos());
                if (box != null && box.getClass().getName().equals("net.fxnt.fxntstorage.simple_storage.SimpleStorageBoxEntity")) {
                    // The regular one-slot capability delegates to the item handler saved in this box's own NBT.
                    // Require the original capability instance; compacting and external handlers use the fallback.
                    try {
                        if (box.getClass().getMethod("getCapabilityHandler").invoke(box) == handler) {
                            return List.of(box);
                        }
                    } catch (ReflectiveOperationException ignored) {
                        // Different addon API; keep the conservative save path.
                    }
                }
            }
        }
        if (!(handler instanceof com.simibubi.create.foundation.blockEntity.behaviour.inventory.VersionedInventoryWrapper)) {
            return List.of();
        }
        var face = packager.targetInventory.getTarget();
        if (face == null || !level.hasChunkAt(face.getConnectedPos())
                || !(level.getBlockEntity(face.getConnectedPos()) instanceof com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity part)
                || !level.hasChunkAt(part.getController())
                || !(level.getBlockEntity(part.getController()) instanceof com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity vault)
                || vault.getClass() != com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity.class
                || !vault.isController()) {
            return List.of();
        }
        int width = vault.getWidth();
        int length = vault.getHeight();
        if (width <= 0 || width > vault.getMaxWidth() || length <= 0 || length > vault.getMaxLength(vault.getMainConnectionAxis(), width)) {
            return List.of();
        }
        var blocks = new ArrayList<net.minecraft.world.level.block.entity.BlockEntity>();
        boolean alongZ = vault.getMainConnectionAxis() == net.minecraft.core.Direction.Axis.Z;
        for (int i = 0; i < length; i++) {
            for (int y = 0; y < width; y++) {
                for (int side = 0; side < width; side++) {
                    var pos = vault.getBlockPos().offset(alongZ ? side : i, y, alongZ ? i : side);
                    if (!level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity member)
                            || !vault.getBlockPos().equals(member.getController())) { return List.of(); }
                    blocks.add(member);
                }
            }
        }
        return blocks;
    }

    private static ServerLevel readLevel(MinecraftServer server, CompoundTag data) {
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(data.getString("level"))));
    }

    private record ChunkLocation(ServerLevel level, ChunkPos pos) {}
    private record SaveGroup(Set<ChunkLocation> chunks, boolean gauge) {}

    private static void verifyCheckpoint(MinecraftServer server, UUID id, CompoundTag receipt, boolean recovering) {
        var evidence = receipt.getList("witnesses", Tag.TAG_COMPOUND);
        if (evidence.isEmpty() || !Set.of("packed", "partial").contains(receipt.getString("result"))
                || !receipt.contains("items") || (recovering && receipt.getBoolean("untrackedInputs"))) {
            finish(server, id, "review", "存盘回读缺少可验证的出包或库存凭据，请核对库存和包裹", receipt);
            return;
        }
        Map<ChunkLocation, List<CompoundTag>> groups = new HashMap<>();
        for (int i = 0; i < evidence.size(); i++) {
            var witness = evidence.getCompound(i);
            var level = readLevel(server, witness);
            if (level == null) {
                if (recovering) { defer(id); }
                else { finish(server, id, "review", "供货维度已卸载，请核对库存和包裹", receipt); }
                return;
            }
            var loc = new ChunkLocation(level, new ChunkPos(BlockPos.of(witness.getLong("pos"))));
            groups.computeIfAbsent(loc, ignored -> new ArrayList<>()).add(witness);
        }
        // A large storage controller can have hundreds of boxes in one chunk. Read and index each
        // chunk once, and do not launch partial reads while a recovery dimension is offline.
        List<CompletableFuture<Boolean>> checks = new ArrayList<>();
        groups.forEach((loc, witnesses) -> checks.add(loc.level.getChunkSource().chunkMap.read(loc.pos)
            .thenApplyAsync(disk -> disk.isPresent() && OrderWitnesses.verify(disk.get(), witnesses, recovering))));
        var verifiedRead = CompletableFuture.allOf(checks.toArray(CompletableFuture[]::new)).thenApply(ignored ->
            checks.stream().allMatch(check -> check.getNow(false)));
        io.whenReady(verifiedRead, verified -> io.shipment(j -> {
            var counts = new CompoundTag();
            if (verified) {
                counts.put("items", receipt.get("items"));
                j.transition(id, receipt.getString("result"), receipt.getString("detail"), counts);
            } else {
                j.transition(id, "review", "存盘回读与打包凭据不一致，请核对库存和包裹", receipt);
            }
            return j.get(id);
        }, record -> {
            withdrawals.remove(id);
            activeData.remove(id);
            if (record.contains("gauge")) {
                blockedGauges.remove(record.getString("gauge"));
                GaugeOrders.completed(id, record.getString("state"));
            }
            notifyResult(server, record);
        }));
    }

    /** Save marked chunks first and spread unknown inventories across subsequent ticks. */
    private static void checkpoint(MinecraftServer server, List<Packed> batch) throws IOException {
        var installed = new ArrayList<Packed>();
        for (var order : batch) {
            var data = activeData.get(order.id);
            var level = readLevel(server, data);
            var pos = BlockPos.of(data.getLong("pos"));
            boolean gaugePresent = !data.contains("gauge") || (level != null && level.hasChunkAt(pos)
                && level.getBlockEntity(pos) instanceof com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlockEntity);
            if (gaugePresent && order.packagers.stream().allMatch(p -> p.getLevel() instanceof ServerLevel l
                    && server.getLevel(l.dimension()) == l && !p.isRemoved() && l.hasChunkAt(p.getBlockPos())
                    && l.getBlockEntity(p.getBlockPos()) == p)) {
                installed.add(order);
            } else {
                finish(server, order.id, "review", "出包后仪表或供货端已卸载或更换", order.counts);
            }
        }
        CompletableFuture<Void> promises = null;
        // Share serialization and the region flush only when the entire dependency set matches.
        // There are no shared mutation markers, success decisions, or waits across factories.
        var groups = new HashMap<SaveGroup, OrderCheckpoint>();
        for (var order : installed) {
            var entry = activeData.get(order.id);
            if (entry.contains("gauge") && promises == null) { promises = OrderCheckpoint.savePromises(server); }
            checkpointInstalled(server, order, entry, groups, promises);
        }
    }

    private static void checkpointInstalled(MinecraftServer server, Packed order, CompoundTag entry,
            Map<SaveGroup, OrderCheckpoint> groups, CompletableFuture<Void> promises) {
        UUID marker = UUID.randomUUID();
        Set<ServerLevel> fullSave = new HashSet<>();
        Set<ChunkLocation> touched = new HashSet<>();
        var blocks = new LinkedHashSet<net.minecraft.world.level.block.entity.BlockEntity>();
        if (entry.contains("gauge")) {
            var level = readLevel(server, entry);
            blocks.add(Objects.requireNonNull(level.getBlockEntity(BlockPos.of(entry.getLong("pos")))));
        }
        for (var packager : order.packagers) {
            blocks.add(packager);
            var source = withdrawals.get(order.id).sources.get(packager);
            if (!source.matches(packager)) {
                finish(server, order.id, "review", "出包后供货容器已更换，请核对库存和包裹", order.counts);
                return;
            }
            if (source.inputs.isEmpty()) {
                fullSave.add((ServerLevel)packager.getLevel());
                order.counts.putBoolean("untrackedInputs", true);
            }
            blocks.addAll(source.inputs);
        }
        var witnesses = new ListTag();
        for (var block : blocks) {
            var target = new SaveTarget(block, marker);
            witnesses.add(target.witness());
            touched.add(new ChunkLocation(target.level, new ChunkPos(target.pos)));
        }
        var receipt = order.counts;
        receipt.put("witnesses", witnesses);
        receipt.putString("result", order.state);
        receipt.putString("detail", order.detail);
        var group = new SaveGroup(Set.copyOf(touched), entry.contains("gauge"));
        var pending = fullSave.isEmpty() ? groups.get(group) : null;
        if (pending == null) {
            pending = new OrderCheckpoint();
            if (group.gauge) { pending.includePromises(promises); }
            for (var key : touched) { pending.addWitness(key.level, key.pos); }
            for (var level : fullSave) { pending.includeOtherDirtyChunks(level); }
            if (fullSave.isEmpty()) { groups.put(group, pending); }
            checkpoints.addLast(pending);
        }
        pending.onFlush(() -> io.shipment(j -> {
            j.transition(order.id, "checkpoint", "", receipt);
            return receipt;
        }, saved -> verifyCheckpoint(server, order.id, saved, false)),
            reason -> finish(server, order.id, "review", reason + "，请核对库存和包裹", receipt));
    }

    private static void defer(UUID id) {
        defer(id, OrderDispatch.Delay.BLOCKED);
    }

    private static void defer(UUID id, OrderDispatch.Delay reason) {
        var data = activeData.remove(id);
        // Keep a packing fence's reservation across the next safe Post window. Releasing it
        // for one tick would let a different requester take the same last slot while we wait.
        if (reason != OrderDispatch.Delay.WORLD && !"checkpoint".equals(data.getString("state"))) {
            withdrawals.remove(id);
        }
        io.dispatch.defer(data, reason);
    }

    private static void executePlayer(MinecraftServer server, UUID id) {
        if (!server.isRunning()) { return; }
        try {
            var packed = process(server, id);
            if (packed != null) { completedOrders.add(packed); }
        } catch (IOException | RuntimeException error) {
            LogUtils.getLogger().error("Create order requires review: {}", id, error);
            finish(server, id, "review", "打包过程异常，请核对库存和包裹", null);
        }
    }


    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public void levelFinished(net.neoforged.neoforge.event.tick.LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) { PackingInbox.drain(level); }
    }

    @SubscribeEvent
    public void tick(ServerTickEvent.Post event) {
        if (!active() || storageFailed) { return; }
        try {
            processTick(event);
        } catch (IOException | RuntimeException failure) {
            storageFailed = true;
            LogUtils.getLogger().error("Order storage suspended. Accepted orders remain on disk for recovery.", failure);
        }
    }

    private void processTick(ServerTickEvent.Post event) throws IOException {
        if (!active()) { return; }
        var server = event.getServer();
        PackingInbox.collect();
        for (int i = deviceResults.size(); i > 0; i--) {
            updateDevice(server, deviceResults.removeFirst());
        }
        io.drain();
        if (!server.isRunning() || storageFailed) { return; }
        int count = checkpoints.size();
        boolean usedChunkBudget = false;
        OrderCheckpoint serialized = null;
        // A pending disk acknowledgement consumes no chunk-serialization budget.
        for (int i = 0; i < count; i++) {
            var next = checkpoints.removeFirst();
            if (next.waitingForWorld()) {
                checkpoints.addLast(next);
                continue;
            }
            if (next.awaitingFlush()) {
                if (!next.advance()) { checkpoints.addLast(next); }
            } else if (!usedChunkBudget) {
                usedChunkBudget = true;
                if (!next.advance()) { serialized = next; }
            } else { checkpoints.addLast(next); }
        }
        // Put the job that consumed this tick's budget behind every waiter, including a slow scan.
        if (serialized != null) { checkpoints.addLast(serialized); }
        var expired = permits.values().stream().filter(p -> p.expires() < server.getTickCount()).toList();
        for (var permit : expired) {
            permits.remove(permit.request().getString("gauge"));
            finish(server, permit.id(), "closed", "仪表需求已失效，未扣货", null);
        }
        GaugeOrders.runDeferred();
        if (storageFailed) { return; }
        if (!completedOrders.isEmpty()) {
            checkpoint(server, List.copyOf(completedOrders));
            completedOrders.clear();
        }
        refreshStock(server.getTickCount());
        for (int i = 0; i < 2 && server.isRunning() && !storageFailed; i++) {
            var data = io.dispatch.poll();
            if (data == null) { break; }
            UUID id = data.getUUID("id");
            activeData.put(id, data);
            executePlayer(server, id);
        }
    }

    private static void refreshStock(int tick) {
        boolean periodic = tick % 10 == 0;
        if (periodic) {
            // Requests arriving while the server drains this set must survive until the next pass.
            for (UUID network : requestedSnapshots) {
                requestedSnapshots.remove(network);
                refreshUntil.put(network, tick + 1200);
            }
            refreshUntil.values().removeIf(until -> until < tick);
            pendingRefresh.retainAll(refreshUntil.keySet());
            pendingRefresh.addAll(refreshUntil.keySet());
        }
        if (!periodic && pendingRefresh.isEmpty()) {
            return;
        }
        var fresh = new HashMap<>(snapshots);
        if (periodic) {
            fresh.keySet().retainAll(refreshUntil.keySet());
        }
        for (var it = pendingRefresh.iterator(); it.hasNext();) {
            UUID network = it.next();
            if (IndependentFactories.deferNetwork(network, null)) {
                continue;
            }
            fresh.put(network, copy(LogisticsManager.getSummaryOfNetwork(network, true)));
            it.remove();
        }
        snapshots = Map.copyOf(fresh);
    }
}
