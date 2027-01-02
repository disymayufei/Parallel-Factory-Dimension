package probe;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.content.logistics.BigItemStack;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour.RequestType;
import com.simibubi.create.content.logistics.packagerLink.LogisticsManager;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterBlockEntity;
import com.simibubi.create.content.logistics.stockTicker.PackageOrderWithCrafts;
import com.simibubi.create.content.logistics.stockTicker.StockTickerBlockEntity;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.items.ItemStackHandler;
import static probe.OrderProbe.check;

/** Artificial on-disk queue, actual stock links, block updates, stock ticker packets and packagers. */
public final class QueueRecoveryProbe {
    private static final int[] COUNTS = {121, 97, 294};
    private static final BlockPos SOURCE = new BlockPos(-12, 65, 19);
    private static final BlockPos DEVICE = new BlockPos(-4, 65, 19);
    private static final Map<String, AtomicInteger> writes = new ConcurrentHashMap<>();
    private static final Map<String, Long> times = new ConcurrentHashMap<>();
    private static volatile long start;
    private static final boolean baseline = Boolean.getBoolean("probe.baseline");
    private int observed;
    private boolean message;
    private int sent;

    public static void record(CompoundTag tag) {
        if (!System.getProperty("probe.mode", "").startsWith("queue-")) { return; }
        String state = tag.getString("state");
        writes.computeIfAbsent(state, ignored -> new AtomicInteger()).incrementAndGet();
        if (state.equals("packed") && start != 0) {
            times.putIfAbsent(tag.getString("address"), (System.nanoTime() - start) / 1_000_000);
        }
    }

    private static BlockPos old(int i) { return new BlockPos(83, 67, 5 + 3 * i); }
    private static BlockPos pack(int i) { return old(i).east(2).north(); }

    private static PackageOrderWithCrafts request(Item item) {
        return PackageOrderWithCrafts.simple(List.of(new BigItemStack(new ItemStack(item), 1)));
    }

    private static void place(OrderProbe probe, ServerLevel level, BlockPos pos, String type) {
        probe.handle(level.getServer(), level, "setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " " + type);
    }

    private static RedstoneRequesterBlockEntity device(ServerLevel level, BlockPos pos) {
        return (RedstoneRequesterBlockEntity)Objects.requireNonNull(level.getBlockEntity(pos), "device " + pos);
    }
    private static PackagerBlockEntity machine(ServerLevel level, BlockPos pos) {
        return (PackagerBlockEntity)Objects.requireNonNull(level.getBlockEntity(pos), "packager " + pos);
    }
    private static ChestBlockEntity chest(ServerLevel level, BlockPos pos) {
        return (ChestBlockEntity)Objects.requireNonNull(level.getBlockEntity(pos.south()), "chest " + pos);
    }
    private static int count(PackagerBlockEntity machine, Item item) {
        int total = 0;
        var boxes = new ArrayList<>(machine.queuedExitingPackages);
        boxes.add(new BigItemStack(machine.heldBox, 1));
        for (var box : boxes) {
            var slots = PackageItem.getContents(box.stack);
            for (int i = 0; i < slots.getSlots(); i++) {
                var stack = slots.getStackInSlot(i);
                if (stack.is(item)) { total += stack.getCount() * box.count; }
            }
        }
        return total;
    }

    private static void line(OrderProbe probe, ServerLevel level, BlockPos source, BlockPos terminal, String name, Item item) {
        place(probe, level, source.south(), "minecraft:chest");
        var chest = chest(level, source);
        chest.setItem(0, new ItemStack(item, item == Items.DIRT ? 33 : 64));
        place(probe, level, source, "create:packager[facing=north]");
        place(probe, level, source.above(), "create:stock_link[face=floor]");
        var link = (PackagerLinkBlockEntity)level.getBlockEntity(source.above());
        place(probe, level, terminal, "create:redstone_requester");
        var r = device(level, terminal);
        r.behaviour.freqId = link.behaviour.freqId;
        r.encodedTargetAdress = name;
        r.allowPartialRequests = false;
        r.encodedRequest = request(item);
        if (item == Items.DIRT) {
            chest.setItem(1, new ItemStack(Items.GRAVEL, 64));
            r.encodedRequest = PackageOrderWithCrafts.simple(List.of(new BigItemStack(new ItemStack(Items.DIRT), 2),
                new BigItemStack(new ItemStack(Items.GRAVEL), 2)));
            var p = machine(level, source);
            var contents = new ItemStackHandler(9);
            contents.setStackInSlot(0, new ItemStack(Items.STICK));
            p.heldBox = PackageItem.containing(contents);
            for (int i = 0; i < 20; i++) { p.queuedExitingPackages.add(new BigItemStack(p.heldBox.copy(), 1)); }
            p.setChanged();
        }
        r.setChanged();
    }

    private static void seed(OrderProbe probe, MinecraftServer server, int size) throws Exception {
        server.saveEverything(false, true, true);
        var dir = server.getWorldPath(LevelResource.ROOT).resolve("data/dimparallel_factory_create_orders");
        check(probe.records(server).isEmpty(), "non-empty seed");
        var ops = server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        int seq = 0;
        for (int i = 0; i < COUNTS.length; i++) {
            var d = device(probe.a, old(i));
            check(machine(probe.a, pack(i)).isTooBusyFor(RequestType.REDSTONE), "busy seed " + i);
            for (int j = 0; j < COUNTS[i] && seq < size; j++) {
                var tag = new CompoundTag();
                UUID id = new UUID(0x125L, ++seq);
                tag.putUUID("id", id);
                tag.putLong("sequence", seq);
                tag.putLong("time", 1_700_000_000_000L + seq);
                tag.putBoolean("redstone", true);
                tag.putBoolean("requireAll", true);
                tag.putString("state", "queued");
                tag.putUUID("network", d.behaviour.freqId);
                tag.putString("level", probe.mode.contains("offline") ? "test:absent_factory" : probe.a.dimension().location().toString());
                tag.putLong("pos", old(i).asLong());
                tag.putString("address", d.encodedTargetAdress);
                tag.put("request", PackageOrderWithCrafts.CODEC.encodeStart(ops, d.encodedRequest).getOrThrow());
                NbtIo.write(tag, dir.resolve(id + ".order"));
            }
        }
        check(seq == size, "seed count");
        if (probe.mode.contains("mixed")) {
            var r = device(probe.b, DEVICE);
            var tag = NbtIo.read(dir.resolve(new UUID(0x125L, 1) + ".order"));
            tag.putString("level", probe.b.dimension().location().toString());
            tag.putLong("pos", DEVICE.asLong());
            tag.putUUID("network", r.behaviour.freqId);
            tag.put("request", PackageOrderWithCrafts.CODEC.encodeStart(ops, r.encodedRequest).getOrThrow());
            tag.putString("address", "do-not-repeat");
            for (int i = 0; i < 74; i++) {
                tag.putLong("sequence", ++seq);
                tag.putUUID("id", new UUID(0x126L, i));
                tag.putString("state", i < 8 ? "packing" : i == 8 ? "review" : "checkpoint");
                if (i >= 9) {
                    var receipt = new CompoundTag();
                    receipt.putString("result", "packed");
                    receipt.put("items", new CompoundTag());
                    receipt.putBoolean("untrackedInputs", i == 9);
                    var list = new ListTag();
                    var witness = new CompoundTag();
                    witness.putString("level", "test:unloaded_witness");
                    witness.putLong("pos", new BlockPos(i, 62, 1).asLong());
                    witness.putUUID("marker", UUID.randomUUID());
                    list.add(witness);
                    receipt.put("witnesses", list);
                    tag.put("contents", receipt);
                }
                NbtIo.write(tag, dir.resolve(tag.getUUID("id") + ".order"));
            }
        }
        System.out.println("QUEUE_SEED " + seq);
        pass(probe, server);
    }

    private static void pass(OrderProbe probe, MinecraftServer server) {
        System.out.println("ORDER_PASS " + probe.mode);
        server.halt(false);
    }

    void tick(OrderProbe probe, MinecraftServer s, int t) throws Exception {
        check("disposable".equals(System.getProperty("probe.local")) && Files.isRegularFile(java.nio.file.Path.of(".tick-test-only")),
            "isolated fixture only");
        String mode = probe.mode;
        boolean seed = mode.startsWith("queue-seed");
        boolean offline = mode.contains("offline");
        boolean unblock = mode.contains("unblock");
        boolean burst = mode.contains("burst");
        boolean pressure = mode.contains("pressure");
        boolean mixed = mode.contains("mixed");
        int extra = mixed ? 74 : 0;
        boolean verify = mode.contains("verify");
        int size = mode.endsWith("-0") ? 0 : mode.endsWith("-511") ? 511 : 512;
        if (t == 4) {
            if (seed || !offline) {
                probe.a = probe.load(s, 1);
                probe.a.setChunkForced(5, 0, true);
                probe.a.getChunk(5, 0);
            }
            probe.b = probe.load(s, 2);
            probe.c = probe.load(s, 3);
            for (var level : List.of(probe.b, probe.c)) {
                level.setChunkForced(-1, 1, true);
                level.getChunk(-1, 1);
            }
        }
        if (seed) {
            if (t == 35) {
                for (int i = 0; i < 3; i++) { line(probe, probe.a, pack(i), old(i), "old" + i, Items.DIRT); }
                line(probe, probe.b, SOURCE, DEVICE, "粉碎", Items.COBBLESTONE);
                line(probe, probe.c, SOURCE, DEVICE, "second", Items.IRON_INGOT);
                place(probe, probe.b, probe.pos, "create:stock_ticker");
                probe.ticker = (StockTickerBlockEntity)probe.b.getBlockEntity(probe.pos);
                probe.ticker.behaviour.freqId = device(probe.c, DEVICE).behaviour.freqId;
                probe.ticker.setChanged();
            }
            if (t == 82) { seed(probe, s, size); }
            return;
        }
        if (verify) {
            if (t == 160) {
                var rows = probe.records(s);
                int n = pressure ? 2 : 1;
                int packed = 2 * n + 1;
                check(rows.size() == size + extra + packed + (pressure ? 48 : 0)
                        && rows.stream().filter(r -> r.getString("state").equals("packed")).count() == packed,
                    "restart changed ledger");
                check(chest(probe.b, SOURCE).countItem(Items.COBBLESTONE) == 64 - n && count(machine(probe.b, SOURCE), Items.COBBLESTONE) == n,
                    "cobble replayed");
                check(chest(probe.c, SOURCE).countItem(Items.IRON_INGOT) == 63 - n && count(machine(probe.c, SOURCE), Items.IRON_INGOT) == n + 1,
                    "iron replayed");
                check(writes.isEmpty(), "a restart wrote an order " + writes);
                System.out.println("QUEUE_VERIFY once-only " + rows.size());
                pass(probe, s);
            }
            return;
        }
        if (t == 65) {
            if (!offline) {
                for (int i = 0; i < 3; i++) {
                    var p = machine(probe.a, pack(i));
                    check(!p.heldBox.isEmpty() && p.queuedExitingPackages.size() == 20 && p.isTooBusyFor(RequestType.REDSTONE),
                        "busy queue after restart " + i + " size=" + p.queuedExitingPackages.size());
                }
            }
            for (var level : List.of(probe.b, probe.c)) {
                var r = device(level, DEVICE);
                var stock = LogisticsManager.getSummaryOfNetwork(r.behaviour.freqId, true).getCountOf(r.encodedRequest.stacks().getFirst().stack);
                check(stock == 64, "expected 64 stock " + stock);
            }
            probe.ticker = (StockTickerBlockEntity)probe.b.getBlockEntity(probe.pos);
            probe.player = new FakePlayer(probe.b, new GameProfile(probe.owner, "QueueTester")) {
                @Override public void sendSystemMessage(Component msg) {
                    System.out.println("QUEUE_USER " + msg.getString());
                    if (msg.getString().contains("已打包并存盘")) { message = true; }
                }
            };
            OrderProbe.online = probe.player;
            check(probe.records(s).size() == size + extra, "seed on first load");
            if (!baseline) { s.getCommands().performPrefixedCommand(s.createCommandSourceStack(), "factoryorders queue"); }
            System.out.println("QUEUE_START old=" + size + " available=64/64");
        }
        if (pressure && t >= 80 && t <= 485 && (t % 20 == 0 || t % 20 == 5)) {
            for (int i = 0; i < 3; ++i) {
                var pulse = old(i).west();
                if (t % 20 == 0) { probe.a.setBlockAndUpdate(pulse, Blocks.REDSTONE_BLOCK.defaultBlockState()); }
                else { probe.a.removeBlock(pulse, false); }
                check(probe.a.hasNeighborSignal(old(i)) == (t % 20 == 0), "old source edge");
            }
        }
        if (t == 80 || burst && t > 80 && t <= 220 && t % 20 == 0 || pressure && t == 480) {
            if (t == 80) { start = System.nanoTime(); }
            for (var level : List.of(probe.b, probe.c)) {
                level.setBlockAndUpdate(DEVICE.west(), Blocks.REDSTONE_BLOCK.defaultBlockState());
                check(level.hasNeighborSignal(DEVICE), "pulse not powered");
            }
            sent++;
        }
        if (t == 85 || burst && t > 85 && t <= 225 && t % 20 == 5 || pressure && t == 485) {
            for (var level : List.of(probe.b, probe.c)) { level.removeBlock(DEVICE.west(), false); }
        }
        if (t == 88) { probe.playerOrder(1); }
        if (pressure && t >= 480 && t % 5 == 0) {
            System.out.println("PRESSURE_TICK t=" + t + " writes=" + writes
                + " saves=" + FxntGaugeProbe.saves + " flushes=" + FxntGaugeProbe.flushes
                + " bBusy=" + cn.disy920.dimparallel_factory.core.IndependentFactories.busy(probe.b)
                + " cBusy=" + cn.disy920.dimparallel_factory.core.IndependentFactories.busy(probe.c));
        }
        if (t == 115 && unblock) {
            var p = machine(probe.a, pack(0));
            p.queuedExitingPackages.removeLast();
            check(!p.isTooBusyFor(RequestType.REDSTONE), "19 packages should allow one order");
        }
        if (t > 88 && observed == 0 && message && device(probe.b, DEVICE).lastRequestSucceeded
                && device(probe.c, DEVICE).lastRequestSucceeded) {
            observed = t - 80;
            System.out.println("QUEUE_ACK ticks=" + observed + " latencyMs=" + times);
        }
        if (t == (pressure ? 540 : unblock ? 395 : burst || offline ? 310 : baseline && size == 511 ? 1280 : 188)) {
            var rows = probe.records(s);
            int accepted = baseline && size == 512 ? 0 : baseline && size == 511 ? 1 : sent * 2 + 1;
            int restored = unblock ? 1 : 0;
            long waiting = rows.stream().filter(x -> x.getString("state").equals("queued")).count();
            long packed = rows.stream().filter(x -> x.getString("state").equals("packed")).count();
            int cobble = count(machine(probe.b, SOURCE), Items.COBBLESTONE);
            int iron = count(machine(probe.c, SOURCE), Items.IRON_INGOT);
            System.out.println("QUEUE_END t=" + t + " waiting=" + waiting + " packed=" + packed + " writes=" + writes
                + " cobble=" + cobble + " iron=" + iron + " player=" + message + " ticks=" + observed + " ms=" + times);
            int outstanding = size + (pressure ? 48 : 0);
            check(rows.size() == outstanding + extra + accepted && waiting == outstanding - restored && packed == accepted + restored, "unexpected ledger states");
            check(rows.stream().map(x -> x.getUUID("id")).distinct().count() == rows.size(), "duplicate id");
            check(rows.stream().noneMatch(x -> x.getString("state").equals("packing")), "stranded packing fence");
            if (mixed) {
                for (var row : rows) {
                    UUID id = row.getUUID("id");
                    if (id.getMostSignificantBits() == 0x126L) {
                        check(row.getString("state").equals(id.getLeastSignificantBits() < 10 ? "review" : "checkpoint"),
                            "unsafe recovery " + row);
                    }
                }
                check(!times.containsKey("do-not-repeat"), "old order replayed");
            }
            check(cobble + chest(probe.b, SOURCE).countItem(Items.COBBLESTONE) == 64, "cobble conservation");
            check(iron + chest(probe.c, SOURCE).countItem(Items.IRON_INGOT) == 64, "iron conservation");
            check(cobble + iron == accepted, "actual boxes");
            if (accepted > 1) {
                check(cobble == sent && iron == sent + 1 && message && observed > 0 && observed <= 50, "healthy order response");
            }
            if (!offline) {
                for (int i = 0; i < 3; i++) {
                    int n = i == 0 ? restored * 2 : 0;
                    if (pressure) {
                        long position = old(i).asLong();
                        check(rows.stream().filter(r -> position == r.getLong("pos") && "queued".equals(r.getString("state"))).count() == 16,
                            "source overflow");
                    }
                    check(chest(probe.a, pack(i)).countItem(Items.DIRT) == 33 - n && count(machine(probe.a, pack(i)), Items.DIRT) == n, "old dirt");
                    check(chest(probe.a, pack(i)).countItem(Items.GRAVEL) == 64 - n && count(machine(probe.a, pack(i)), Items.GRAVEL) == n, "old gravel");
                }
            }
            if (unblock) {
                check(rows.stream().anyMatch(row -> row.getUUID("id").equals(new UUID(0x125L, 1)) && row.getString("state").equals("packed")),
                    "first queued ID expected");
            }
            pass(probe, s);
        }
    }
}
