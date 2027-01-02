package safetyprobe;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.FactoryChunkPins;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import com.simibubi.create.Create;
import com.simibubi.create.content.kinetics.belt.BeltHelper;
import com.simibubi.create.content.kinetics.belt.BeltShapes;
import com.simibubi.create.content.kinetics.deployer.DeployerFakePlayer;
import com.simibubi.create.content.kinetics.deployer.DeployerHandler;
import com.simibubi.create.content.logistics.BigItemStack;
import com.simibubi.create.content.logistics.chute.ChuteShapes;
import com.simibubi.create.content.logistics.packagerLink.RequestPromise;
import com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackGraphSync;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.display.FlapDisplaySection;
import com.simibubi.create.content.logistics.packagerLink.RequestPromiseQueue;
import net.minecraft.world.phys.Vec3;
import java.util.HashMap;
import com.simibubi.create.foundation.utility.TickBasedCache;
import com.simibubi.create.content.logistics.packager.InventorySummary;
import com.simibubi.create.content.trains.signal.SignalEdgeGroup;
import java.util.concurrent.ConcurrentMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.createmod.catnip.data.WorldAttached;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod("safety_probe")
@EventBusSubscriber(modid = "safety_probe")
public class SafetyProbe {
    static final Map<ServerLevel, DeployerFakePlayer> players = new HashMap<>();
    static final UUID network = UUID.randomUUID();
    static final BlockPos pos = new BlockPos(5, 64, 5);
    static final AtomicInteger calls = new AtomicInteger();
    static final WorldAttached<Object> data = new WorldAttached<>(level -> new Object());
    static final TrackGraph graph = new TrackGraph();
    static final TrackGraphSync sync = new TrackGraphSync();
    static final TickBasedCache<Integer, TickBasedCache<GlobalPos, Integer>> caches = new TickBasedCache<>(400, true);
    static final InventorySummary summary = new InventorySummary();
    static final SignalEdgeGroup group = new SignalEdgeGroup(UUID.randomUUID());
    static int ticks;

    @SubscribeEvent
    public static void init(ServerTickEvent.Pre event) throws Exception {
        if (++ticks != 8) {
            return;
        }
        var server = event.getServer();
        var existing = Create.LOGISTICS.logisticsNetworks;
        System.out.println("SAFETY_RELOADED networks=" + existing.size());
        if (!existing.isEmpty() && (!(existing instanceof ConcurrentMap) || existing.values().stream().anyMatch(n -> n.totalLinks.size() != 800))) {
            throw new AssertionError("Lost network on reload");
        }
        summary.add(new ItemStack(Items.GOLD_INGOT, 5));
        summary.add(new ItemStack(Items.IRON_INGOT, 2));
        for (Class<?> owner : new Class<?>[] {BeltShapes.class, ChuteShapes.class}) {
            for (String field : new String[] {"cache", "collisionCache"}) {
                var read = owner.getDeclaredField(field);
                read.setAccessible(true);
                if (!(read.get(null) instanceof ConcurrentMap)) {
                    throw new AssertionError(owner + " " + field);
                }
            }
        }
        for (int i = 0; i < 8; i++) {
            var owner = UUID.randomUUID();
            var name = FactoryRuntime.require(server).ensureOwned(owner);
            var key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(name));
            var level = FactoryRuntime.loader(server).load(key).orElseThrow();
            level.setChunkForced(0, 0, true);
            FactoryChunkPins.TICKETS.forceChunk(level, BlockPos.ZERO, 0, 0, true, true);
            level.getChunkAt(pos);
            players.put(level, new DeployerFakePlayer(level, owner));
        }
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) throws Exception {
        if (ticks < 55 || ticks >= 155 || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        var player = players.get(level);
        if (player == null) {
            return;
        }
        if (!DimensionTickCoordinator.isParallelThread() || data.get(level) != data.get(level)) {
            throw new AssertionError("World ownership");
        }
        var stack = new ItemStack(Items.GOLD_INGOT);
        BeltHelper.isItemUpright(stack);
        RedstoneLinkNetworkHandler.Frequency.of(stack);
        BeltShapes.getCollisionShape(BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:belt")).defaultBlockState());
        ChuteShapes.getCollisionShape(BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:chute")).defaultBlockState());
        var from = new TrackNode(new TrackNodeLocation(ticks * 2, 65, 0).in(level), TrackGraph.nextNodeId(), new Vec3(0, 1, 0));
        var to = new TrackNode(new TrackNodeLocation(ticks * 2 + 1, 65, 0).in(level), TrackGraph.nextNodeId(), new Vec3(0, 1, 0));
        graph.addNode(from);
        graph.addNode(to);
        var edge = new TrackEdge(from, to, null, TrackMaterial.ANDESITE);
        graph.putConnection(from, to, edge);
        graph.getPoints(EdgePointType.STATION);
        graph.getBounds(level);
        sync.nodeAdded(graph, from);
        sync.nodeAdded(graph, to);
        sync.edgeAdded(graph, from, to, edge);
        sync.edgeDataChanged(graph, from, to, edge);
        if (graph.getConnectionsFrom(from).get(to) != edge) {
            throw new AssertionError("Missing connection");
        }
        FlapDisplaySection.getFlapCycle("alphabet");
        var at = GlobalPos.of(level.dimension(), pos.offset(ticks, 0, 0));
        var links = caches.get(1, () -> new TickBasedCache<>(400, false));
        links.put(at, 1);
        links.cleanUp();
        group.putAdjacent(player.getUUID());
        if (summary.getStacksByCount().size() != 2) {
            throw new AssertionError("Partial summary");
        }
        Create.LOGISTICS.linkAdded(network, at, null);
        Create.LOGISTICS.linkLoaded(network, at);
        var queue = Create.LOGISTICS.getQueuedPromises(network);
        queue.add(new RequestPromise(new BigItemStack(stack, 3)));
        queue.itemEnteredSystem(stack, 1);
        queue.getTotalPromisedAndRemoveExpired(stack, -1);
        var ripe = Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, 3);
        level.setBlockAndUpdate(pos, ripe);
        player.getInventory().clearContent();
        DeployerHandler.safeOnUse(ripe, level, pos, player, InteractionHand.MAIN_HAND,
            new BlockHitResult(pos.getCenter(), Direction.UP, pos, false));
        int berries = player.getInventory().countItem(Items.SWEET_BERRIES);
        if (berries < 2 || berries > 3 || !DeployerHandler.CAPTURED_BLOCK_DROPS_VIEW.isEmpty()) {
            throw new AssertionError("Drop count " + berries + " at " + at);
        }
        calls.incrementAndGet();
    }

    @SubscribeEvent
    public static void verify(ServerTickEvent.Post event) {
        if (ticks != 155) {
            return;
        }
        var net = Create.LOGISTICS.logisticsNetworks.get(network);
        var stack = new ItemStack(Items.GOLD_INGOT);
        int total = net.panelPromises.getTotalPromisedAndRemoveExpired(stack, -1);
        System.out.println("SAFETY_RESULT calls=" + calls + " total=" + total + " links=" + net.totalLinks.size());
        if (calls.get() != 800 || total != 1600 || net.totalLinks.size() != 800 || net.loadedLinks.size() != 800) {
            throw new AssertionError("Concurrent update lost");
        }
        if (graph.getNodes().size() != 1600 || Create.RAILWAYS.signalEdgeGroups.get(null) != null) {
            throw new AssertionError("Railway index");
        }
        if (caches.getIfPresent(1).size() != 800 || group.adjacent.size() != 8) {
            throw new AssertionError("Lost cached links or signal adjacency");
        }
        caches.invalidate(1);
        if (caches.getIfPresent(1) != null) {
            throw new AssertionError("Stale cached links");
        }
        var notifications = new AtomicInteger();
        var queue = new RequestPromiseQueue(() -> {});
        queue.setOnChanged(() -> {
            if (Thread.holdsLock(queue)) {
                throw new AssertionError("Callback under queue lock");
            }
            notifications.incrementAndGet();
        });
        queue.add(new RequestPromise(new BigItemStack(stack, 1)));
        queue.add(new RequestPromise(new BigItemStack(stack, 1)));
        queue.tick();
        queue.getTotalPromisedAndRemoveExpired(stack, 1);
        if (notifications.get() != 4) {
            throw new AssertionError("Callback lost");
        }
        net.panelPromises.forceClear(stack);
        if (Create.LOGISTICS.hasQueuedPromises(network)) {
            throw new AssertionError("Stale promises");
        }
        System.out.println("SAFETY_PASS");
        event.getServer().halt(false);
    }
}
