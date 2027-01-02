package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.travel.FactoryTravel;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundChunkBatchReceivedPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/** Exercise the normal travel code, with an in-process player connection and no client. */
final class PlayerHandoff {
    private static final AtomicBoolean inTick = new AtomicBoolean();
    private static final AtomicInteger background = new AtomicInteger(), occupied = new AtomicInteger();
    private static final BlockPos home = new BlockPos(4, 142, 4);
    private static final boolean shared = mode.equals("managed-players");
    private static final java.util.UUID guestId = new java.util.UUID(0x1234567L, 0xabc124L);
    private static ServerPlayer visitor, guest;
    private static Peer first, second;
    private static int entered, left, previous, trips;
    private static volatile boolean active;
    private static long local;
    private static long sampleStart, occupiedTime;
    private static int emptyStart;
    private static int previousStone;
    private static int accepted, edits, moves, chunks, sentEvents, contests, guestOnly;
    private static BlockPos placed;

    static void onChunk(net.neoforged.neoforge.event.level.ChunkWatchEvent.Sent event) {
        if ((event.getPlayer() == visitor || event.getPlayer() == guest) && event.getLevel() == slow) {
            check(!inTick.get(), "chunk send overlapped world update");
            sentEvents++;
        }
    }

    private static final class Peer {
        final ServerPlayer player;
        int lastTeleport = -1, batches, sequence;

        Peer(MinecraftServer server, BlockPos origin, GameProfile profile) {
            var main = server.overworld();
            main.getChunkAt(origin);
            main.setBlockAndUpdate(origin.below(), Blocks.STONE.defaultBlockState());
            main.setBlockAndUpdate(origin, Blocks.AIR.defaultBlockState());
            main.setBlockAndUpdate(origin.above(), Blocks.AIR.defaultBlockState());
            player = new ServerPlayer(server, main, profile, ClientInformation.createDefault());
            var connection = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(connection);
            new ServerGamePacketListenerImpl(server, connection, player, CommonListenerCookie.createInitial(profile, false)) {
                @Override public void send(Packet<?> packet, PacketSendListener callback) {
                    observe(packet);
                }
            };
            player.moveTo(origin.getX() + .5, origin.getY(), origin.getZ() + .5, 0, 0);
            main.addNewPlayer(player);
        }

        void observe(Packet<?> packet) {
            if (packet instanceof net.minecraft.network.protocol.game.ClientboundBundlePacket bundle) {
                // NeoForge bundles the chunk with its auxiliary-light data.
                bundle.subPackets().forEach(this::observe);
            } else if (packet instanceof ClientboundPlayerPositionPacket position) {
                lastTeleport = position.getId();
            } else if (packet instanceof ClientboundLevelChunkWithLightPacket && player.serverLevel() == slow) {
                check(!inTick.get(), "chunk packet during simulation");
                chunks++;
            } else if (packet instanceof ClientboundChunkBatchFinishedPacket) {
                batches++;
            }
        }

        void acknowledgeTravel() {
            check(lastTeleport >= 0, "missing position packet");
            player.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(lastTeleport));
            check(!player.isChangingDimension(), "position acknowledgement");
            lastTeleport = -1;
            accepted++;
        }

        void interact(BlockPos support) {
            var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0), Direction.UP, support, false);
            player.connection.handleUseItemOn(new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, hit, ++sequence));
        }

        void sendChunks() {
            if (batches > 0) {
                player.connection.handleChunkBatchReceived(new ServerboundChunkBatchReceivedPacket(4));
                batches--;
            }
            player.connection.chunkSender.sendNextChunks(player);
        }
    }

    private static ServerboundContainerClickPacket click(ServerPlayer viewer, boolean taking) {
        var menu = viewer.containerMenu;
        check(menu != viewer.inventoryMenu, "chest closed prematurely");
        var stack = new ItemStack(Items.IRON_INGOT, 4);
        var changes = new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<ItemStack>();
        changes.put(0, taking ? ItemStack.EMPTY : stack);
        return new ServerboundContainerClickPacket(menu.containerId, menu.getStateId(), 0, 0,
            ClickType.PICKUP, taking ? stack : ItemStack.EMPTY, changes);
    }

    private static void packets(int age) {
        if (age == 4 && shared) {
            check(FactoryTravel.enter(guest, slow.dimension().location()) == 1, "guest admission");
            second.acknowledgeTravel();
            check(guest.serverLevel() == slow && slow.players().size() == 2, "joint presence");
        }
        if (age <= 20) {
            first.sendChunks();
        }
        if (shared && age >= 4) {
            second.sendChunks();
        }
        if (age == 3) {
            double to = visitor.getX() + 0.10;
            visitor.connection.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(to, visitor.getY(), visitor.getZ(), true));
            check(Math.abs(visitor.getX() - to) < 0.0001, "movement rejected");
            moves++;
        }
        if (age == 5) {
            placed = visitor.blockPosition().east(2);
            slow.setBlockAndUpdate(placed.below(), Blocks.STONE.defaultBlockState());
            slow.setBlockAndUpdate(placed, Blocks.AIR.defaultBlockState());
            slow.setBlockAndUpdate(placed.above(), Blocks.AIR.defaultBlockState());
            visitor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CHEST));
            first.interact(placed.below());
            check(slow.getBlockState(placed).is(Blocks.CHEST) && visitor.getMainHandItem().isEmpty(), "chest placement");
            ((Container)slow.getBlockEntity(placed)).setItem(0, new ItemStack(Items.IRON_INGOT, 4));
        }
        if (age == 6) {
            first.interact(placed);
            if (shared) {
                second.interact(placed);
                check(guest.containerMenu != guest.inventoryMenu, "guest did not open shared chest");
            }
            check(visitor.containerMenu != visitor.inventoryMenu, "chest did not open");
        }
        if (age == 7 || age == 8) {
            // Both send the slot version they saw before either click was processed.
            ServerPlayer winner = shared && trips % 2 == 1 ? guest : visitor;
            ServerPlayer other = winner == visitor ? guest : visitor;
            var command = click(winner, age == 7);
            var simultaneous = shared && age == 7 ? click(other, true) : null;
            winner.connection.handleContainerClick(command);
            if (simultaneous != null) {
                other.connection.handleContainerClick(simultaneous);
                check(other.containerMenu.getCarried().isEmpty(), "gave the same stack to both players");
                contests++;
            }
            var menu = winner.containerMenu;
            check(menu.getCarried().getCount() == (age == 7 ? 4 : 0)
                && items(slow, placed) + menu.getCarried().getCount() == 4, "container delta");
        }
        if (age == 9) {
            visitor.closeContainer();
            if (shared) {
                guest.closeContainer();
            }
            check(items(slow, placed) == 4, "container contents");
            ((Container)slow.getBlockEntity(placed)).clearContent();
            slow.removeBlock(placed, false);
            edits++;
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what + " round=" + ticks);
        }
    }

    static void before(Object world) {
        if (!active || world != slow) {
            return;
        }
        check(inTick.compareAndSet(false, true), "two owners");
        if (!slow.players().isEmpty()) {
            check(!IndependentFactories.independentWorker(), "player in independent world");
            occupied.incrementAndGet();
            if (!shared) {
                return;
            }
        } else {
            check(IndependentFactories.independentWorker(), "empty factory not independent");
            background.incrementAndGet();
        }
        // Same synthetic 95 ms delay before and after admitting players in the shared test.
        long stop = System.nanoTime() + 95 * MS;
        long remaining;
        while ((remaining = stop - System.nanoTime()) > 0) {
            LockSupport.parkNanos(remaining);
        }
    }

    static void after(Object world) {
        if (world == slow) {
            inTick.set(false);
        }
    }

    static void tick(MinecraftServer server) throws Exception {
        check(ticks < 440, "player timeout");
        if (ticks == 8) {
            check(IndependentFactories.enabled(), "inactive");
            first = new Peer(server, home, new GameProfile(actor, "ClockTester"));
            visitor = first.player;
            if (shared) {
                second = new Peer(server, home.east(4), new GameProfile(guestId, "ClockGuest"));
                guest = second.player;
            }
            slow = load(server, FactoryRuntime.require(server).ensureOwned(actor));
            if (shared) {
                var factories = FactoryRuntime.require(server);
                var key = slow.dimension().location().toString();
                factories.invite(key, actor, guestId);
                factories.accept(key, guestId);
                factories.setPermission(key, actor, guestId, "container", true);
            }
            ((Container)slow.getBlockEntity(chest.above())).setItem(0, new ItemStack(Items.COBBLESTONE, 64));
            active = !shared;
            return;
        }
        // Let the dedicated server finish any initial chunk-generation catch-up first.
        int warmup = shared ? 120 : 30;
        if (ticks < warmup) {
            return;
        }
        if (shared && ticks < warmup + 60) {
            if (ticks == warmup) {
                IndependentFactories.acquire(slow);
                active = true;
                sampleStart = System.nanoTime();
                emptyStart = background.get();
            }
            return;
        }
        if (shared && ticks == warmup + 60) {
            log("SHARED EMPTY mainTicks=60 backgroundStarts=" + (background.get() - emptyStart)
                + " ms=" + (System.nanoTime() - sampleStart) / 1e6 + " warmup=" + warmup);
        }
        if (entered == 0) {
            if (ticks - left < 12 || background.get() < previous + 2 || !inTick.get()) {
                return;
            }
            if (trips == 3) {
                IndependentFactories.acquire(slow);
                active = false;
                check(items(slow, chest) + items(slow, chest.above()) == 64, "hopper conservation");
                check(occupied.get() == (shared ? 75 : 60) && background.get() > previous, "ownership counters");
                log("PLAYER PACKETS teleports=" + accepted + " moves=" + moves + " chests=" + edits
                    + " chunks=" + chunks + " sentEvents=" + sentEvents);
                check(accepted == (shared ? 12 : 6) && moves == 3 && edits == 3 && chunks > 0 && chunks == sentEvents, "packet counts");
                if (shared) {
                    check(contests == 3 && guestOnly == 15, "shared presence");
                    log("SHARED PASS sameSlot=" + contests + " guestOnlyTicks=" + guestOnly
                        + " joinedMS=" + occupiedTime / 1e6);
                }
                log("PLAYER PASS trips=" + trips + " joined=" + occupied + " background=" + background + " total=64");
                log("DONE");
                server.halt(false);
                return;
            }
            var stamp = System.nanoTime();
            check(FactoryTravel.enterOwn(visitor) == 1, "entry");
            first.acknowledgeTravel();
            check(!inTick.get() && !IndependentFactories.busy(slow), "busy after entry");
            check(visitor.serverLevel() == slow && slow.players().contains(visitor)
                && !server.overworld().players().contains(visitor), "player registered twice");
            entered = ticks;
            local = slow.getGameTime();
            previousStone = items(slow, chest);
            sampleStart = System.nanoTime();
            log("PLAYER ENTER trip=" + (trips + 1) + " ms=" + (System.nanoTime() - stamp) / 1e6);
            return;
        }
        check(!inTick.get() && !IndependentFactories.busy(slow), "occupied handoff");
        check(slow.getGameTime() - local == ticks - entered, "joined clock");
        packets(ticks - entered);
        if (ticks - entered == 10) {
            var pos = chest.east(2);
            slow.setBlockAndUpdate(pos, Blocks.GOLD_BLOCK.defaultBlockState());
            check(slow.getBlockState(pos).is(Blocks.GOLD_BLOCK), "edit");
            slow.removeBlock(pos, false);
            try {
                FactoryRuntime.loader(server).requestUnload(slow.dimension(), actor);
                throw new AssertionError("occupied factory accepted unload");
            } catch (IllegalStateException expected) {
                check(!FactoryRuntime.loader(server).isClosing(slow.dimension()), "unexpected closing");
            }
        }
        if (ticks - entered == 20) {
            check(items(slow, chest) > previousStone, "hopper stopped");
            check(FactoryTravel.leave(visitor) == 1, "return");
            first.acknowledgeTravel();
            check(visitor.serverLevel() == server.overworld() && !slow.players().contains(visitor)
                && visitor.blockPosition().equals(home), "return location or player list");
        }
        if (shared && ticks - entered > 20) {
            check(slow.players().size() == 1 && slow.players().contains(guest)
                && guest.serverLevel() == slow, "guest alone in factory");
            guestOnly++;
            if (ticks - entered == 25) {
                check(FactoryTravel.leave(guest) == 1, "guest return");
                second.acknowledgeTravel();
                check(guest.serverLevel() == server.overworld() && guest.blockPosition().equals(home.east(4)),
                    "guest return location");
            }
        }
        if (ticks - entered == (shared ? 25 : 20)) {
            occupiedTime += System.nanoTime() - sampleStart;
            check(slow.players().isEmpty(), "players left behind");
            trips++;
            previous = background.get();
            entered = 0;
            left = ticks;
            log("PLAYER LEAVE home=" + visitor.blockPosition().toShortString());
        }
    }
}
