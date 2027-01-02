package probe;

import cn.disy920.dimparallel_factory.factory.travel.FactoryTravel;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem;
import com.simibubi.create.content.logistics.tunnel.BeltTunnelBlock;
import com.simibubi.create.content.logistics.tunnel.BrassTunnelBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.SidedFilteringBehaviour;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;

@Mod("tunnel_probe")
@EventBusSubscriber(modid = "tunnel_probe")
public class TunnelProbe {
    private static final List<TunnelProbe> factories =
            List.of(new TunnelProbe(1), new TunnelProbe(2), new TunnelProbe(3));

    private final int id;
    private static final int PAIRS = 6;
    private static final boolean IN_FLIGHT = Boolean.getBoolean("tunnel.inFlight");
    private Item straight() {
        return switch (id) {
            case 1 -> Items.IRON_INGOT;
            case 2 -> Items.COPPER_INGOT;
            default -> Items.GOLD_INGOT;
        };
    }

    private Item branch() {
        return switch (id) {
            case 1 -> Items.COAL;
            case 2 -> Items.REDSTONE;
            default -> Items.LAPIS_LAZULI;
        };
    }
    private boolean done;

    public TunnelProbe() {
        this.id = 0;
    }

    private TunnelProbe(int id) {
        this.id = id;
    }

    private final List<BlockPos> sites = new ArrayList<>();
    private final Map<BlockPos, BrassTunnelBlockEntity> originals = new HashMap<>();
    private ServerLevel level;
    private ServerPlayer player;
    private ResourceKey<Level> key;
    private int ticks, departed, returned, runs;
    private volatile int unloads;
    private void log(String msg) {
        System.out.println("TUNNEL_" + id + " " + ticks + " " + msg);
    }

    @SubscribeEvent
    public static void unload(ChunkEvent.Unload e) {
        if (e.getChunk().getPos().x == 0 && e.getChunk().getPos().z == -1) {
            for (var test : factories) {
                if (test.level == e.getLevel()) {
                    ++test.unloads;
                    test.log("unloaded 0,-1 " + Thread.currentThread().getName());
                }
            }
        }
    }

    private void belt(BlockPos start, BlockPos end, Direction.Axis axis) {
        var shaft = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:shaft")).defaultBlockState()
            .setValue(RotatedPillarBlock.AXIS, axis);
        level.setBlockAndUpdate(start, shaft);
        level.setBlockAndUpdate(end, shaft);
        BeltConnectorItem.createBelts(level, start, end);
    }

    private void motor(BlockPos p, Direction facing) {
        var motor = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:creative_motor"));
        level.setBlockAndUpdate(p, motor.defaultBlockState().setValue(BlockStateProperties.FACING, facing));
        var be = (CreativeMotorBlockEntity)level.getBlockEntity(p);
        be.generatedSpeed.setValue(64);
    }

    private void feed(Item item) {
        for (var p : sites) {
            var from = p.below().west(3);
            var belt = (BeltBlockEntity)level.getBlockEntity(from);
            var side = (BeltBlockEntity)level.getBlockEntity(p.below().south());
            if (belt.getMovementFacing() != Direction.EAST || side.getMovementFacing() != Direction.SOUTH
                    || belt.getSpeed() == 0 || side.getSpeed() == 0) {
                throw new AssertionError("bad drive " + p);
            }
            var handler = level.getCapability(Capabilities.ItemHandler.BLOCK, from, Direction.UP);
            if (handler == null || !handler.insertItem(0, new ItemStack(item), false).isEmpty()) {
                throw new AssertionError("cannot feed " + p);
            }
        }
    }

    private void countOutputs() {
        for (var p : sites) {
            var box = new AABB(p).inflate(8);
            var items = level.getEntitiesOfClass(ItemEntity.class, box);
            int east = 0;
            int south = 0;
            for (var item : items) {
                var stack = item.getItem();
                if (stack.is(straight()) && item.getX() > p.getX() + 4 && Math.abs(item.getZ() - p.getZ() - 0.5) < 1) {
                    east += stack.getCount();
                } else if (stack.is(branch()) && item.getZ() > p.getZ() + 4 && Math.abs(item.getX() - p.getX() - 0.5) < 1) {
                    south += stack.getCount();
                } else {
                    throw new AssertionError("misrouted " + stack + " " + item.position() + " from " + p);
                }
                item.discard();
            }
            log("route " + p + " east " + straight() + "=" + east + " south " + branch() + "=" + south);
            int expected = PAIRS + (IN_FLIGHT && runs > 0 ? 1 : 0);
            if (east != expected || south != expected) {
                throw new AssertionError("missing outputs at " + p);
            }
        }
    }

    private void setup() {
        for (int x : new int[]{-12, 6}) {
            for (int z : new int[]{-1, 18}) {
                var p = new BlockPos(x, 66, z);
                sites.add(p);
                belt(p.below().west(3), p.below().east(4), Direction.Axis.Z);
                motor(p.below().west(3).south(), Direction.NORTH);
                belt(p.below().south(), p.below().south(4), Direction.Axis.X);
                motor(p.below().south(4).west(), Direction.EAST);
            }
        }
    }

    private void place() {
        var block = (BeltTunnelBlock)BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:brass_tunnel"));
        for (var p : sites) {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(block));
            var hit = new BlockHitResult(Vec3.atBottomCenterOf(p), Direction.UP, p.below(), false);
            var result = player.getMainHandItem().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
            if (!level.getBlockState(p).is(block) || !level.getBlockState(p).canSurvive(level, p)) {
                throw new AssertionError("bad layout " + p + " " + result + " " + level.getBlockState(p) + " " + level.getBlockState(p.below()));
            }
        }
    }

    private void click(SidedFilteringBehaviour f, BlockPos p, Direction direction, ItemStack stack) {
        if (p.getX() != 6) {
            var filter = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:filter")));
            filter.set(AllDataComponents.FILTER_ITEMS, ItemContainerContents.fromItems(List.of(stack)));
            filter.set(AllDataComponents.FILTER_ITEMS_BLACKLIST, false);
            stack = filter;
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var hit = new BlockHitResult(Vec3.atCenterOf(p).add(Vec3.atLowerCornerOf(direction.getNormal()).scale(0.5)), direction, p, false);
        f.onShortInteract(player, InteractionHand.MAIN_HAND, direction, hit);
    }

    private void inspect(boolean configure) {
        int bad = 0;
        for (var p : sites) {
            var t = (BrassTunnelBlockEntity)level.getBlockEntity(p);
            if (configure) {
                var f = (SidedFilteringBehaviour)t.getBehaviour(FilteringBehaviour.TYPE);
                click(f, p, Direction.EAST, new ItemStack(straight()));
                click(f, p, Direction.SOUTH, new ItemStack(branch()));
            }
            if (returned != 0 && ticks == returned + 45 && t == originals.get(p)) {
                throw new AssertionError("not reloaded " + p);
            }
            originals.put(p, t);
            boolean east = t.testFlapFilter(Direction.EAST, new ItemStack(straight()))
                    && !t.testFlapFilter(Direction.EAST, new ItemStack(branch()));
            boolean south = t.testFlapFilter(Direction.SOUTH, new ItemStack(branch()))
                    && !t.testFlapFilter(Direction.SOUTH, new ItemStack(straight()));
            if (!east || !south) {
                log("FAIL " + p + " east=" + east + " south=" + south + " " + t.getBlockState()
                    + " " + t.saveWithFullMetadata(level.registryAccess()));
                ++bad;
            }
        }
        if (bad != 0) {
            throw new AssertionError("failed " + bad + "/" + sites.size());
        }
        log("ok " + sites.size() + " tunnels");
    }

    private void enter() {
        if (FactoryTravel.enterOwn(player) != 1) {
            throw new AssertionError("enter failed");
        }
        player.hasChangedDimension();
        level = player.serverLevel();
        key = level.dimension();
        log("entered " + key + " " + player.position());
    }

    @SubscribeEvent
    public static void pre(ServerTickEvent.Pre event) {
        try {
            boolean finished = true;
            for (var test : factories) {
                if (!test.done) {
                    test.run(event.getServer());
                }
                finished &= test.done;
            }
            if (finished) {
                System.out.println("TUNNEL_PASS");
                event.getServer().halt(false);
            }
        } catch (Throwable failure) {
            System.out.println("TUNNEL_FAIL " + failure);
            failure.printStackTrace();
            event.getServer().halt(false);
        }
    }

    private void run(net.minecraft.server.MinecraftServer server) {
        if (++ticks == 5) {
            GameProfile profile = new GameProfile(new UUID(42, id), "TunnelTester" + id);
            player = new ServerPlayer(server, server.overworld(), profile, ClientInformation.createDefault());
            var connection = new Connection(PacketFlow.SERVERBOUND);
            new io.netty.channel.embedded.EmbeddedChannel(connection);
            new ServerGamePacketListenerImpl(server, connection,
                player, CommonListenerCookie.createInitial(profile, false)) {
                @Override public void send(Packet<?> packet, PacketSendListener callback) {}
            };
            server.overworld().addNewPlayer(player);
            enter();
        }
        if (ticks == 90) {
            setup();
        }
        if (ticks == 110) {
            place();
        }
        if (ticks == 145) {
            inspect(true);
        }
        int elapsed = returned > 0 ? ticks - returned : ticks - 120;
        if (returned != 0 && elapsed == 45) {
            inspect(false);
        }
        // 首批可错开供货，先验证每条线单独工作时的实际出口，再观察返回后的并行分流。
        int offset = returned == 0 && Boolean.getBoolean("tunnel.offsetFirstBatch") ? (id - 1) * 5 : 0;
        int sinceFeed = elapsed - 50 - offset;
        if (sinceFeed >= 0 && sinceFeed < PAIRS * 40 && sinceFeed % 20 == 0) {
            feed(sinceFeed % 40 == 0 ? branch() : straight());
        }
        if (elapsed == 160 + PAIRS * 40) {
            inspect(false);
            countOutputs();
            if (++runs > 2) {
                log("PASS cycles=" + (runs - 1));
                done = true;
                return;
            }
        }
        int leaveAt = 160 + PAIRS * 40 + (IN_FLIGHT ? 25 : 0);
        if (IN_FLIGHT && (elapsed == leaveAt - 24 || elapsed == leaveAt - 4)) {
            feed(elapsed == leaveAt - 24 ? branch() : straight());
        }
        if (elapsed == leaveAt) {
            if (FactoryTravel.leave(player) != 1) {
                throw new AssertionError("leave failed");
            }
            player.hasChangedDimension();
            departed = ticks;
            returned = 0;
            log("left " + level.players().size());
        }
        if (departed != 0 && returned == 0 && (runs == 1 ? ticks - departed >= 320 && unloads == runs : server.getLevel(key) == null)) {
            if (unloads != runs) {
                throw new AssertionError("unloads=" + unloads);
            }
            if ((runs == 1) != (server.getLevel(key) == level)) {
                throw new AssertionError("unexpected level lifetime");
            }
            log("chunk cycle " + runs + " same level=" + (server.getLevel(key) == level));
            returned = ticks;
            enter();
        }
        if (departed != 0 && ticks - departed > 1300) {
            throw new AssertionError("timeout " + level.getChunkSource().getLoadedChunksCount());
        }
    }
}
