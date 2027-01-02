package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.core.CreateLogisticsRoutes;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.logistics.CreateOrders;
import com.simibubi.create.content.logistics.BigItemStack;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import com.simibubi.create.content.logistics.redstoneRequester.RedstoneRequesterBlockEntity;
import com.simibubi.create.content.logistics.stockTicker.PackageOrderWithCrafts;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;

/** Both ends run through the product scheduler. Only the supplier is deliberately slow. */
public final class CreatePulse {
    private static volatile int persisted;
    private static int acknowledged, confirmations;

    public static void persisted(String state) {
        if (pulse && ("packed".equals(state) || "short".equals(state))) {
            persisted = ticks;
        }
    }

    public static void acknowledged() {
        if (pulse) {
            confirmations++;
            acknowledged = ticks;
            log("PULSE ACK durableTick=" + persisted + " deviceTick=" + acknowledged + " count=" + confirmations);
        }
    }
    private static final BlockPos packer = new BlockPos(3, 89, 3);
    private static final BlockPos request = new BlockPos(9, 89, 3);
    private static final AtomicBoolean simulating = new AtomicBoolean();
    private static volatile int chunkBacklog, loaded, maxBacklog;
    private static volatile boolean ticking;
    private static final AtomicInteger delays = new AtomicInteger();
    private static final ItemStack iron = new ItemStack(Items.IRON_INGOT);
    private static final boolean cold = mode.contains("cold");
    private static final boolean missing = mode.contains("missing");
    private static final boolean empty = mode.contains("empty");
    private static ServerLevel consumer;
    private static UUID network;
    private static volatile boolean measure, fired, released, sawInitial, sawFinal;
    private static int zeros;
    private static long largestGap;
    private static int overBudget;
    private static int started;

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }

    private static void setup(MinecraftServer server) throws Exception {
        check(IndependentFactories.enabled() && CreateOrders.active(), "inactive modules");
        var service = FactoryRuntime.require(server);
        slow = load(server, service.ensureOwned(actor));
        fast = load(server, service.addForPlayer(actor, 1, id -> false));
        consumer = mode.endsWith("local") ? slow : fast;
        slow.setBlockAndUpdate(packer.south(), Blocks.CHEST.defaultBlockState());
        if (!empty) {
            ((Container)slow.getBlockEntity(packer.south())).setItem(0, iron.copyWithCount(64));
        }
        var commands = server.getCommands();
        var source = server.createCommandSourceStack();
        commands.performPrefixedCommand(source.withLevel(slow), "setblock 3 89 3 create:packager[facing=north]");
        commands.performPrefixedCommand(source.withLevel(slow), "setblock 3 90 3 create:stock_link[face=floor]");
        var link = (PackagerLinkBlockEntity)slow.getBlockEntity(packer.above());
        check(link.getPackager() != null, "no packager");
        network = missing ? UUID.randomUUID() : link.behaviour.freqId;
        commands.performPrefixedCommand(source.withLevel(consumer), "setblock 9 89 3 create:redstone_requester");
        var device = (RedstoneRequesterBlockEntity)consumer.getBlockEntity(request);
        device.behaviour.freqId = network;
        device.encodedRequest = PackageOrderWithCrafts.simple(List.of(new BigItemStack(iron.copy(), 3)));
        device.encodedTargetAdress = "clock-pulse";
        device.allowPartialRequests = false;
        device.setChanged();
        log("PULSE SETUP mode=" + mode + " network=" + network);
        if (cold) {
            started = ticks;
            last = System.nanoTime();
            measure = true;
        }
    }

    static void before(Object world) {
        if (!measure) {
            return;
        }
        if (world == slow) {
            check(IndependentFactories.independentWorker(), "supplier left background scheduler");
            check(simulating.compareAndSet(false, true), "overlapping supplier ticks");
            var chunks = slow.getChunkSource();
            chunkBacklog = chunks.getPendingTasksCount();
            maxBacklog = Math.max(maxBacklog, chunkBacklog);
            loaded = chunks.getLoadedChunksCount();
            ticking = slow.isPositionEntityTicking(packer);
            delays.incrementAndGet();
            long stop = System.nanoTime() + 105 * MS;
            long remaining;
            while ((remaining = stop - System.nanoTime()) > 0) {
                LockSupport.parkNanos(remaining);
            }
        }
        if (world == consumer) {
            check(IndependentFactories.independentWorker(), "requester left background scheduler");
            if (fired && !released) {
                consumer.removeBlock(request.east(), false);
                released = true;
            } else if (!fired && (cold || (delays.get() >= 5 && simulating.get()))) {
                int links = CreateLogisticsRoutes.LOADED.suppliers(network).size();
                consumer.setBlockAndUpdate(request.east(), Blocks.REDSTONE_BLOCK.defaultBlockState());
                check(consumer.hasNeighborSignal(request), "no redstone signal");
                fired = true;
                log("PULSE EDGE busy=" + simulating.get() + " links=" + links + " thread=" + Thread.currentThread().getName());
            }
        }
    }

    static void after(Object world) {
        if (world == slow) {
            simulating.set(false);
        }
    }

    static void tick(MinecraftServer server) throws Exception {
        if (ticks == 8) {
            setup(server);
        }
        if (ticks < (cold ? 9 : 20)) {
            return;
        }
        check(ticks < 400, "pulse timed out");
        int stock = CreateOrders.workerSnapshot(network).getCountOf(iron);
        if ((!measure || cold) && ticks % 20 == 1) {
            log("PULSE WARMUP tick=" + ticks + " local=" + slow.getGameTime() + " stock=" + stock
                + " pending=" + chunkBacklog + " maxPending=" + maxBacklog + " loaded=" + loaded + " ticking=" + ticking
                + " busy=" + IndependentFactories.busy(slow) + " active=" + CreateOrders.processing()
                + " links=" + CreateLogisticsRoutes.LOADED.suppliers(network).size());
        }
        if (stock == 64) {
            sawInitial = true;
        }
        if (stock == 61) {
            sawFinal = true;
        }
        if (!measure && ticks >= 60) {
            if (!sawInitial) {
                if (ticks == 160) {
                    IndependentFactories.acquire(slow);
                    var link = (PackagerLinkBlockEntity)slow.getBlockEntity(packer.above());
                    log("PULSE DIAG network=" + network + " actual=" + link.behaviour.freqId
                        + " chest=" + items(slow, packer.south()) + " live="
                        + com.simibubi.create.content.logistics.packagerLink.LogisticsManager
                            .getSummaryOfNetwork(network, true).getCountOf(iron));
                    throw new AssertionError("no initial stock");
                }
                return;
            }
            started = ticks;
            measure = true;
            log("PULSE READY tick=" + ticks + " stock=" + stock);
            last = System.nanoTime();
        } else if (measure) {
            long now = System.nanoTime();
            long elapsed = now - last;
            largestGap = Math.max(largestGap, elapsed);
            if (elapsed > 75 * MS) {
                overBudget++;
            }
            last = now;
            if (stock == 0 && (sawInitial || sawFinal)) {
                zeros++;
            }
        }
        // Record the actual async write and the in-world notification independently. Reading
        // the file alone can observe a committed order before the next ServerTickEvent.Post.
        if (persisted > 0 && acknowledged == 0) {
            check(ticks - persisted < 20, "lost device receipt");
            return;
        }
        if (ticks < started + 90 || ticks % 10 != 0 || acknowledged == 0 || ticks - acknowledged < 5) {
            return;
        }
        var journal = server.getWorldPath(LevelResource.ROOT).resolve("data/dimparallel_factory_create_orders");
        try (var files = Files.walk(journal)) {
            var rows = files.filter(path -> path.toString().endsWith(".order")).toList();
            if (rows.isEmpty()) {
                return;
            }
            check(rows.size() == 1, "duplicate pulse");
            var row = NbtIo.read(rows.getFirst());
            var state = row.getString("state");
            if (ticks < 350 && (List.of("queued", "packing", "checkpoint").contains(state)
                    || state.equals("packed") && !sawFinal)) {
                return;
            }
            IndependentFactories.quiesce(server);
            measure = false;
            var device = (RedstoneRequesterBlockEntity)consumer.getBlockEntity(request);
            var machine = (PackagerBlockEntity)slow.getBlockEntity(packer);
            int remaining = items(slow, packer.south());
            int packed = 0;
            if (PackageItem.isPackage(machine.heldBox)) {
                var contents = PackageItem.getContents(machine.heldBox);
                for (int i = 0; i < contents.getSlots(); i++) {
                    var stack = contents.getStackInSlot(i);
                    if (stack.is(Items.IRON_INGOT)) {
                        packed += stack.getCount();
                    }
                }
            }
            log("PULSE RESULT mode=" + mode + " state=" + state + " stock=" + stock
                + " remaining=" + remaining + " packed=" + packed + " success=" + device.lastRequestSucceeded
                + " zeros=" + zeros + " worstMS=" + largestGap / 1e6 + " gapsAbove75=" + overBudget);
            check(fired && released && row.getBoolean("redstone"), "redstone edge");
            check(confirmations == 1 && persisted > 0 && acknowledged >= persisted
                && acknowledged - persisted < 20, "wrong or late receipt");
            if (empty) {
                check(persisted < 208 && state.equals("short") && remaining == 0 && packed == 0, "true stockout delayed");
            } else if (missing) {
                check(persisted >= 208 && persisted < 300 && state.equals("short"), "unbounded or early missing supplier");
                check(!device.lastRequestSucceeded && packed == 0 && remaining == 64, "unexpected extraction");
            } else {
                check(state.equals("packed"), "order journal");
                check(device.lastRequestSucceeded && remaining == 61 && packed == 3 && machine.queuedExitingPackages.isEmpty(), "shipment");
                check((sawInitial || cold) && sawFinal && zeros == 0, "stock snapshots");
            }
            log("DONE");
            server.halt(false);
        }
    }
}
