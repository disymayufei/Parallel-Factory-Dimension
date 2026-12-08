package cn.disy920.dimparallel_factory.logistics;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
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
    private static final Set<UUID> playerOrders = new HashSet<>();
    private static java.util.concurrent.Semaphore admission;
    private static boolean polling;
    private static UUID preparingPlayer;
    private static int verifying;
    private static OrderCheckpoint checkpoint;
    private static final Map<UUID, CompoundTag> activeData = new HashMap<>();
    private static volatile boolean storageFailed;
    private static final List<Packed> completedGauges = new ArrayList<>();
    private static final Map<UUID,Integer> refreshUntil = new HashMap<>();
    private static final Set<UUID> requestedSnapshots = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static volatile Map<UUID, InventorySummary> snapshots = Map.of();

    @SubscribeEvent
    public void start(ServerStartedEvent event) throws IOException {
        if (DimensionTickCoordinator.serverFeaturesEnabled()) {
            var recovered = new CreateOrderJournal(event.getServer().getWorldPath(LevelResource.ROOT)
                .resolve("data/dimparallel_factory_create_orders"));
            blockedGauges.addAll(recovered.blockedGauges());
            playerOrders.addAll(recovered.waitingPlayerOrders());
            admission = new java.util.concurrent.Semaphore(512 - playerOrders.size());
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
        playerOrders.clear();
        activeData.clear();
        checkpoint = null;
        polling = false;
        preparingPlayer = null;
        verifying = 0;
        storageFailed = false;
        refreshUntil.clear();
        completedGauges.clear();
        GaugeOrders.clear();
        snapshots = Map.of();
        requestedSnapshots.clear();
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
        if (storageFailed) {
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
            if (!admission.tryAcquire()) {
                if (player != null) { player.sendSystemMessage(Component.literal("物流订单队列已满，请稍后重试。")); }
                return false;
            }
            boolean queued = io.trySubmit(j -> j.get(j.enqueue(data)), record -> {
                playerOrders.add(record.getUUID("id"));
                if (record.hasUUID("owner")) {
                    var online = level.getServer().getPlayerList().getPlayer(record.getUUID("owner"));
                    if (online != null) { online.sendSystemMessage(message(record)); }
                }
            });
            if (!queued) {
                admission.release();
                if (player != null) { player.sendSystemMessage(Component.literal("物流存盘繁忙，请稍后重试。")); }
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
        return storageFailed || completedGauges.size() >= 4 || checkpoint != null || preparingPlayer != null || verifying != 0 || io.busy()
            || (blockedGauges.contains(key) && !permits.containsKey(key));
    }

    static UUID beginGauge(MinecraftServer server, CompoundTag data) {
        String key = data.getString("gauge");
        var permit = permits.remove(key);
        if (permit != null) {
            if (permit.request.equals(data)) { return permit.id; }
            finish(server, permit.id, "closed", "仪表配方已改变，未扣货", null);
            return null;
        }
        if (!blockedGauges.add(key)) { return null; }
        if (preparingGauges + permits.size() >= 32) {
            blockedGauges.remove(key);
            return null;
        }
        preparingGauges++;
        var request = data.copy();
        io.submit(j -> j.beginGauge(request), id -> {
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

    static void gaugeReview(MinecraftServer server, UUID id, InventorySummary actual) throws IOException {
        var counts = new CompoundTag();
        counts.put("items", InventorySummary.CODEC.encodeStart(server.registryAccess().createSerializationContext(NbtOps.INSTANCE), actual).getOrThrow());
        finish(server, id, "review", "仪表配料实际出包量与计划不一致", counts);
    }

    static void gaugePacked(MinecraftServer server, UUID id, Set<PackagerBlockEntity> packagers, boolean full, InventorySummary actual) throws IOException {
        var counts = new CompoundTag();
        counts.put("items", InventorySummary.CODEC.encodeStart(server.registryAccess().createSerializationContext(NbtOps.INSTANCE), actual).getOrThrow());
        completedGauges.add(new Packed(id, packagers, full ? "packed" : "partial", "已打包物品数量 " + actual.getTotalCount(), counts));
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
        }).then(Commands.literal("review").requires(src -> src.hasPermission(2)).executes(ctx -> {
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
                    blockedGauges.remove(record.getString("gauge"));
                    notifyResult(ctx.getSource().getServer(), "closed", record);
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

    private static void finish(MinecraftServer server, UUID id, String state, String detail, CompoundTag counts) {
        var savedCounts = counts == null ? null : counts.copy();
        io.submit(j -> {
            j.transition(id, state, detail, savedCounts);
            return j.get(id);
        }, record -> {
            activeData.remove(id);
            if (record.contains("gauge")) {
                if (!state.equals("review")) { blockedGauges.remove(record.getString("gauge")); }
                GaugeOrders.completed(id, state);
            }
            notifyResult(server, state, record);
        });
    }

    private static void notifyResult(MinecraftServer server, String state, CompoundTag record) {
        if (playerOrders.remove(record.getUUID("id"))) { admission.release(); }
        if (record.getBoolean("redstone")) {
            var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(record.getString("level"))));
            var pos = BlockPos.of(record.getLong("pos"));
            if (level != null && level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof RedstoneRequesterBlockEntity device
                    && device.behaviour.freqId.equals(record.getUUID("network"))) {
                boolean success = state.equals("packed") || state.equals("partial") && !record.getBoolean("requireAll");
                device.lastRequestSucceeded = success;
                device.notifyUpdate();
                CatnipServices.NETWORK.sendToClientsAround(level, pos, 32, new RedstoneRequesterEffectPacket(pos, success));
            }
        }
        if (record.hasUUID("owner")) {
            var player = server.getPlayerList().getPlayer(record.getUUID("owner"));
            if (player != null) { player.sendSystemMessage(message(record)); }
        }
    }

    private record Forwarded(com.simibubi.create.content.logistics.packager.PackagingRequest request, int before) {}

    static record Output(ItemStack held, int queueSize, List<Forwarded> forwarding) {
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
            verifying++;
            verifyCheckpoint(server, id, data.getCompound("contents"), true);
            return null;
        }
        UUID network = data.getUUID("network");
        var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(data.getString("level"))));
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
        if (LogisticallyLinkedBehaviour.getAllPresent(network, true).isEmpty()) {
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
        var plans = LogisticsManager.findPackagersForRequest(network, order, null, data.getString("address"));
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
        Map<PackagerBlockEntity, Output> before = new HashMap<>();
        plans.keySet().forEach(p -> before.put(p, new Output(p, plans.get(p))));
        if (!data.getString("state").equals("packing")) {
            preparingPlayer = id;
            io.submit(j -> {
                j.transition(id, "packing", "", null);
                return j.get(id);
            }, durable -> {
                preparingPlayer = null;
                activeData.put(id, durable);
                executePlayer(server, id);
            });
            return null;
        }
        LogisticsManager.performPackageRequests(plans);
        var counts = new InventorySummary();
        before.forEach((p, output) -> {
            output.countNew(p, counts);
            p.setChanged(); // Create's queued-box branch can return before notifyUpdate().
        });
        LogisticsManager.SUMMARIES.invalidate(network);
        LogisticsManager.ACCURATE_SUMMARIES.invalidate(network);
        requestedSnapshots.add(network);
        if (counts.isEmpty()) {
            finish(server, id, "review", "打包机未产生可核实的包裹", null);
            return null;
        }
        var savedCounts = new CompoundTag();
        savedCounts.put("items", InventorySummary.CODEC.encodeStart(ops, counts).getOrThrow());
        boolean full = true;
        var detail = new StringJoiner("、");
        for (var expected : requested.getStacks()) {
            int got = counts.getCountOf(expected.stack);
            full &= got == expected.count;
            detail.add(expected.stack.getHoverName().getString() + " " + got + "/" + expected.count);
        }
        return new Packed(id, Set.copyOf(before.keySet()), full ? "packed" : "partial", detail.toString(), savedCounts);
    }

    private static final String CHECKPOINT_MARKER = "dimparallel_factory_checkpoint";

    private record SaveTarget(ServerLevel level, BlockPos pos, UUID marker) {
        SaveTarget(net.minecraft.world.level.block.entity.BlockEntity block, UUID marker) {
            this((ServerLevel)block.getLevel(), block.getBlockPos(), marker);
            block.getPersistentData().putUUID(CHECKPOINT_MARKER, marker);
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

    private static List<net.minecraft.world.level.block.entity.BlockEntity> localInputs(PackagerBlockEntity packager, ServerLevel level) {
        var handler = packager.targetInventory.getInventory();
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

    private static void verifyCheckpoint(MinecraftServer server, UUID id, CompoundTag receipt, boolean recovering) {
        var evidence = receipt.getList("witnesses", Tag.TAG_COMPOUND);
        Map<ChunkLocation, CompletableFuture<Optional<CompoundTag>>> reads = new HashMap<>();
        List<CompletableFuture<Boolean>> checks = new ArrayList<>();
        for (int i = 0; i < evidence.size(); i++) {
            var witness = evidence.getCompound(i);
            var level = readLevel(server, witness);
            if (level == null) {
                verifying--;
                if (recovering) { defer(id); }
                else { finish(server, id, "review", "供货维度已卸载，请核对库存和包裹", receipt); }
                return;
            }
            var loc = new ChunkLocation(level, new ChunkPos(BlockPos.of(witness.getLong("pos"))));
            var read = reads.computeIfAbsent(loc, key -> level.getChunkSource().chunkMap.read(key.pos));
            var expected = witness.getCompound("expected");
            var pos = BlockPos.of(witness.getLong("pos"));
            checks.add(read.thenApplyAsync(disk -> disk.isPresent() &&
                disk.get().getList("block_entities", Tag.TAG_COMPOUND).stream().anyMatch(tag -> {
                    var block = (CompoundTag)tag;
                    if (witness.hasUUID("marker")) {
                        return pos.getX() == block.getInt("x") && pos.getY() == block.getInt("y") && pos.getZ() == block.getInt("z")
                            && block.getCompound("NeoForgeData").hasUUID(CHECKPOINT_MARKER)
                            && witness.getUUID("marker").equals(block.getCompound("NeoForgeData").getUUID(CHECKPOINT_MARKER));
                    }
                    // Pre-async receipts used full block NBT instead of a post-mutation marker.
                    var stored = block.copy();
                    stored.remove("keepPacked");
                    if (!recovering || !expected.getString("id").equals("create:packager")) { return stored.equals(expected); }
                    for (String key : List.of("id","x","y","z","NeoForgeData","HeldBox","QueuedExitingPackages")) {
                        if (!Objects.equals(stored.get(key), expected.get(key))) { return false; }
                    }
                    return expected.getCompound("NeoForgeData").hasUUID("dimparallel_factory_checkpoint");
                })));
        }
        io.submit(j -> {
            // Only the order I/O thread waits for detached chunk data.
            boolean verified = !(recovering && receipt.getBoolean("untrackedInputs")) && !checks.isEmpty() && checks.stream().allMatch(CompletableFuture::join);
            var counts = new CompoundTag();
            if (verified) {
                counts.put("items", receipt.get("items"));
                j.transition(id, receipt.getString("result"), receipt.getString("detail"), counts);
            } else {
                j.transition(id, "review", "存盘回读与打包凭据不一致，请核对库存和包裹", receipt);
            }
            return j.get(id);
        }, record -> {
            verifying--;
            activeData.remove(id);
            if (record.contains("gauge")) {
                if (!record.getString("state").equals("review")) { blockedGauges.remove(record.getString("gauge")); }
                GaugeOrders.completed(id, record.getString("state"));
            }
            notifyResult(server, record.getString("state"), record);
        });
    }

    /** Save marked chunks first and spread unknown inventories across subsequent ticks. */
    private static void checkpoint(MinecraftServer server, List<Packed> batch) throws IOException {
        UUID marker = UUID.randomUUID();
        Map<PackagerBlockEntity, List<SaveTarget>> targets = new HashMap<>();
        Set<ServerLevel> fullSave = new HashSet<>();
        Set<ChunkLocation> touched = new HashSet<>();
        for (var order : batch) {
            var witnesses = new ListTag();
            var entry = activeData.get(order.id);
            if (entry.contains("gauge")) {
                var level = readLevel(server, entry);
                var gauge = level.getBlockEntity(BlockPos.of(entry.getLong("pos")));
                if (gauge == null) { throw new IllegalStateException("Gauge unloaded during dispatch"); }
                gauge.setChanged();
                var target = new SaveTarget(gauge, marker);
                witnesses.add(target.witness());
                touched.add(new ChunkLocation(level, new ChunkPos(target.pos)));
            }
            for (var packager : order.packagers) {
                var evidence = targets.computeIfAbsent(packager, p -> {
                    var level = (ServerLevel)p.getLevel();
                    var inputs = localInputs(p, level);
                    var locations = new ArrayList<SaveTarget>();
                    locations.add(new SaveTarget(p, marker));
                    if (inputs.isEmpty()) { fullSave.add(level); }
                    for (var input : inputs) { locations.add(new SaveTarget(input, marker)); }
                    return locations;
                });
                if (evidence.size() == 1) { order.counts.putBoolean("untrackedInputs", true); }
                for (var target : evidence) {
                    witnesses.add(target.witness());
                    touched.add(new ChunkLocation(target.level, new ChunkPos(target.pos)));
                }
            }
            var receipt = order.counts;
            receipt.put("witnesses", witnesses);
            receipt.putString("result", order.state);
            receipt.putString("detail", order.detail);
        }
        var pending = new OrderCheckpoint();
        for (var key : touched) { pending.addWitness(key.level, key.pos); }
        for (var level : fullSave) { pending.includeOtherDirtyChunks(level); }
        if (batch.stream().anyMatch(order -> activeData.get(order.id).contains("gauge"))) {
            pending.savePromises(server);
        }
        pending.uncertain = () -> {
            for (var order : batch) {
                finish(server, order.id, "review", "供货区块在存盘期间卸载，请核对库存和包裹", order.counts);
            }
        };
        pending.afterFlush = () -> {
            verifying += batch.size();
            for (var order : batch) {
                var receipt = order.counts;
                io.submit(j -> {
                    j.transition(order.id, "checkpoint", "", receipt);
                    return receipt;
                }, saved -> verifyCheckpoint(server, order.id, saved, false));
            }
        };
        checkpoint = pending;
    }

    private static void defer(UUID id) {
        activeData.remove(id);
        io.submit(j -> { j.defer(id); return true; }, ignored -> {});
    }

    private static void executePlayer(MinecraftServer server, UUID id) {
        if (!server.isRunning()) { return; }
        try {
            var packed = process(server, id);
            if (packed != null) { checkpoint(server, List.of(packed)); }
        } catch (IOException | RuntimeException error) {
            LogUtils.getLogger().error("Create order requires review: {}", id, error);
            finish(server, id, "review", "打包过程异常，请核对库存和包裹", null);
        }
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
        io.drain();
        if (!server.isRunning()) { return; }
        if (checkpoint != null && checkpoint.advance()) { checkpoint = null; }
        var expired = permits.values().stream().filter(p -> p.expires() < server.getTickCount()).toList();
        for (var permit : expired) {
            permits.remove(permit.request().getString("gauge"));
            finish(server, permit.id(), "closed", "仪表需求已失效，未扣货", null);
        }
        GaugeOrders.runDeferred();
        if (storageFailed) { return; }
        if (!completedGauges.isEmpty()) {
            checkpoint(server, List.copyOf(completedGauges));
            completedGauges.clear();
        }
        if (server.getTickCount() % 10 == 0) {
            var fresh = new HashMap<UUID, InventorySummary>();
            requestedSnapshots.forEach(network -> refreshUntil.put(network, server.getTickCount() + 1200));
            requestedSnapshots.clear();
            refreshUntil.values().removeIf(until -> until < server.getTickCount());
            for (var network : refreshUntil.keySet()) {
                fresh.put(network, copy(LogisticsManager.getSummaryOfNetwork(network, true)));
            }
            snapshots = Map.copyOf(fresh);
        }
        if (!polling && preparingPlayer == null && verifying == 0 && checkpoint == null && !io.busy() && server.getTickCount() % 2 == 0) {
            polling = true;
            io.submit(j -> {
                UUID id = j.poll();
                return id == null ? null : j.get(id);
            }, data -> {
                polling = false;
                if (data == null) { return; }
                UUID id = data.getUUID("id");
                if (checkpoint != null || verifying != 0) { defer(id); return; }
                activeData.put(id, data);
                executePlayer(server, id);
            });
        }
    }
}
