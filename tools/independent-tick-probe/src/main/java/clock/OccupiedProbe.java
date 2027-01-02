package clock;

import static clock.ClockProbe.*;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.DimParallelMod;
import cn.disy920.dimparallel_factory.factory.travel.GearTripStatus;
import cn.disy920.dimparallel_factory.core.FactoryPlayers;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.travel.FactoryTravel;
import com.mojang.authlib.GameProfile;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import io.netty.channel.embedded.EmbeddedChannel;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.game.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.network.handling.ServerPayloadContext;
import net.neoforged.neoforge.network.payload.ClientboundCustomSetTimePayload;

/** The same Netty-to-server path for both test modes, including real Connection.tick calls. */
public final class OccupiedProbe {
    private static final boolean joined = mode.endsWith("-control");
    private static final boolean cpu = mode.contains("-cpu");
    private static final boolean traffic = mode.endsWith("-traffic");
    private static final boolean freeze = mode.endsWith("-freeze");
    private static final boolean sable = mode.endsWith("-sable");
    private static final String marker = "clock_probe:sable_tracking";
    private static final UUID invitee = new UUID(0x1234567L, 0xabc129L);
    private static final AtomicInteger updates = new AtomicInteger(), workerInputs = new AtomicInteger();
    private static final AtomicInteger mainInputs = new AtomicInteger(), gameTicks = new AtomicInteger();
    private static final ExecutorService net = Executors.newSingleThreadExecutor(Thread.ofPlatform()
        .daemon(true).name("probe-network").factory());
    private static final HashSet<String> waits = new HashSet<>();
    private static final List<Long> gaps = new ArrayList<>();
    private static volatile boolean active, measuring;
    private static int overlaps, totalWaits, audits, accepted, chunks, watches, turns, starts;
    private static volatile long start, lastSample;
    private static Client owner, guest;
    private static String key;
    private static Vec3 origin;
    private static BlockPos target;
    private static ChunkPos shipChunk;
    private static CompletableFuture<?> waiting;
    private static int phaseStart, testStage;
    private static int packetsSent;
    private static long clockStart;
    private static long pausedClock;
    private static volatile boolean handoff;
    private static boolean flushed, home;
    private static int tripStarted, tripFinished, worldTimes;
    private static CompletableFuture<?> stale, returned;
    private static UUID trip;
    private static final AtomicInteger ghosts = new AtomicInteger();
    private static final AtomicInteger samples = new AtomicInteger();
    private static int peakQueue, expectedSamples, stats;

    private static final class Client extends LoginProbe.Wire {
        ServerPlayer player;
        EmbeddedChannel local;
        int sequence;
        int ticksSeen;
        boolean tracking;
        int state, window;
        final AtomicInteger broadcasts = new AtomicInteger();
        final AtomicInteger shipChunks = new AtomicInteger();

        void login(MinecraftServer server, UUID id, String name, BlockPos home) throws Exception {
            local = LoginProbe.open(server, new GameProfile(id, name), this);
            player = server.getPlayerList().getPlayer(id);
            ack();
            server.getConnection().getConnections().add(this);
            var level = server.overworld();
            level.setBlockAndUpdate(home.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(home, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(home.above(), Blocks.AIR.defaultBlockState());
            player.connection.teleport(home.getX()+.5, home.getY(), home.getZ()+.5, 0, 0);
            ack();
            check(FactoryTravel.enter(player, slow.dimension().location()) == 1, "entry " + name);
            ack();
            tracking = true;
        }

        void ack() {
            check(position >= 0, "missing teleport");
            player.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(position));
            position = -1;
            accepted++;
        }

        @Override public void tick() {
            ticksSeen++;
            super.tick();
        }

        @Override public void send(Packet<?> packet, PacketSendListener callback, boolean flush) {
            super.send(packet, callback, flush);
            observe(packet);
        }

        void observe(Packet<?> packet) {
            if (packet instanceof ClientboundBundlePacket bundle) {
                bundle.subPackets().forEach(this::observe);
            } else if (packet instanceof ClientboundSystemChatPacket chat && marker.equals(chat.content().getString())) {
                broadcasts.incrementAndGet();
            } else if (packet instanceof ClientboundSystemChatPacket chat && chat.content().getString().contains("上次调度")) {
                String text = chat.content().getString();
                check(text.contains(joined ? "主线程逐刻等待" : "独立运行（有玩家）") && text.contains(" TPS")
                    && text.contains("排队中的玩家操作") && !busy.get(), "stats " + text);
                stats++;
                log("OCCUPIED stats " + text);
            } else if (packet instanceof ClientboundCustomPayloadPacket custom
                    && custom.payload() instanceof GearTripStatus status && handoff) {
                check(this == owner && slow.getServer().isSameThread(), "unexpected gear packet");
                if (status.phase() == GearTripStatus.Phase.STARTED) {
                    check(trip == null, "two starts");
                    trip = status.trip();
                    tripStarted = ticks;
                } else {
                    check(tripFinished == 0 && status.phase() == GearTripStatus.Phase.SUCCEEDED
                        && status.trip().equals(trip), "gear failed or stale");
                    tripFinished = ticks;
                    tracking = false;
                }
            } else if (packet instanceof ClientboundCustomPayloadPacket custom
                    && custom.payload() instanceof ClientboundCustomSetTimePayload time) {
                timeReceived(time.gameTime());
            } else if (packet instanceof ClientboundSetTimePacket time) {
                timeReceived(time.getGameTime());
            } else if (packet instanceof ClientboundLevelChunkWithLightPacket chunk && tracking && player.serverLevel() == slow) {
                check(!busy.get() && slow.getServer().isSameThread(), "chunk packet while updating");
                // Sable's initial sync bundle carries its own plot chunk without a vanilla watch event.
                if (sable && shipChunk.x == chunk.getX() && shipChunk.z == chunk.getZ()) {
                    shipChunks.incrementAndGet();
                } else {
                    chunks++;
                }
            } else if (packet instanceof ClientboundChunkBatchFinishedPacket) {
                incoming(new ServerboundChunkBatchReceivedPacket(4));
            } else if (packet instanceof ClientboundKeepAlivePacket keep) {
                incoming(new ServerboundKeepAlivePacket(keep.getId()));
            } else if (tracking && player.serverLevel() == slow && (packet instanceof ClientboundContainerSetSlotPacket
                    || packet instanceof ClientboundBlockChangedAckPacket || packet instanceof ClientboundOpenScreenPacket)) {
                // In the joined control, vanilla ServerPlayer.tick can directly broadcast slot changes.
                boolean joinedSlot = (joined || (freeze && !FactoryPlayers.handlesConnection(player.connection)))
                    && packet instanceof ClientboundContainerSetSlotPacket
                    && DimensionTickCoordinator.getCurrentDimension() == slow;
                check(joinedSlot || (!busy.get() && slow.getServer().isSameThread()), "published unfinished data");
            }
        }

        void timeReceived(long clock) {
            if (tracking && measuring) {
                check(!busy.get() && slow.getServer().isSameThread()
                    && clock == slow.getGameTime(), "time sync before completion");
                worldTimes++;
            }
        }

        void incoming(Packet<?> packet) {
            net.execute(() -> receive(packet));
        }

        void receive(Packet<?> packet) {
            try {
                if (local != null && isConnected()) {
                    channelRead0(local.pipeline().context(this), packet);
                }
            } catch (Throwable problem) {
                error.compareAndSet(null, problem);
            }
        }

        void interact(BlockPos support) {
            var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0), Direction.UP, support, false);
            incoming(new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, hit, ++sequence));
            packetsSent++;
        }

        void menu() {
            var menu = player.containerMenu;
            check(menu != player.inventoryMenu, "container not open");
            window = menu.containerId;
            state = menu.getStateId();
        }

        void click(boolean taking) {
            var four = new ItemStack(Items.IRON_INGOT, 4);
            var changed = new Int2ObjectOpenHashMap<ItemStack>();
            changed.put(0, taking ? ItemStack.EMPTY : four);
            incoming(new ServerboundContainerClickPacket(window, state, 0, 0, ClickType.PICKUP,
                taking ? four : ItemStack.EMPTY, changed));
            packetsSent++;
        }

        void logout(MinecraftServer server) {
            tracking = false;
            check(server.getConnection().getConnections().remove(this), "not connected");
            server.getPlayerList().remove(player);
            local.finishAndReleaseAll();
        }
    }

    private static void audit(Runnable action) {
        var done = new CompletableFuture<Void>();
        waiting = done;
        net.execute(() -> {
            try {
                var context = new ServerPayloadContext(owner.player.connection, ResourceLocation.parse("clock_probe:observe"));
                context.enqueueWork(() -> {
                    try {
                        check(slow.getServer().isSameThread() && !busy.get(), "mod task overlapped");
                        action.run();
                        audits++;
                        done.complete(null);
                    } catch (Throwable failure) {
                        done.completeExceptionally(failure);
                    }
                }).whenComplete((value, failure) -> {
                    if (failure != null) {
                        done.completeExceptionally(failure);
                    }
                });
            } catch (Throwable failure) {
                done.completeExceptionally(failure);
            }
        });
    }

    public static void gameplay(ServerPlayer player) {
        if (residents && active && player.serverLevel() == slow) {
            check(!busy.get() && slow.getServer().isSameThread(), "concurrent doTick");
            if (measuring) {
                gameTicks.incrementAndGet();
            }
        }
    }

    public static void packet(ServerGamePacketListenerImpl listener, String name) {
        if (residents && active && listener.player.serverLevel() == slow) {
            if (IndependentFactories.independentWorker()) {
                check(DimensionTickCoordinator.getCurrentDimension() == slow, "wrong owner");
                workerInputs.incrementAndGet();
            } else {
                check(slow.getServer().isSameThread() && !busy.get(), "network packet overlap " + name);
                mainInputs.incrementAndGet();
            }
        }
    }

    public static void acquire(ServerLevel level) {
        if (residents && measuring && level == slow && busy.get() && level.getServer().isSameThread()) {
            totalWaits++;
            var frames = StackWalker.getInstance().walk(stream -> stream.skip(4).limit(5)
                .map(f -> f.getClassName().substring(f.getClassName().lastIndexOf('.') + 1) + "." + f.getMethodName())
                .toList().toString());
            if (waits.add(frames) && waits.size() <= 8) {
                log("OCCUPIED acquire=" + frames);
            }
        }
    }

    static void sent(ChunkWatchEvent.Sent event) {
        if (active && event.getLevel() == slow && (event.getPlayer() == owner.player || event.getPlayer() == guest.player)) {
            check(!busy.get(), "chunk watch while busy");
            watches++;
        }
    }

    static void before(Object world) {
        if (world != slow || !active) {
            return;
        }
        check(busy.compareAndSet(false, true), "overlap");
        if (measuring || handoff) {
            check(IndependentFactories.independentWorker() != joined, "wrong scheduler");
            long end = System.nanoTime() + 95 * MS, left;
            while ((left = end - System.nanoTime()) > 0) {
                if (cpu) {
                    Thread.onSpinWait();
                } else {
                    LockSupport.parkNanos(left);
                }
            }
            updates.incrementAndGet();
        }
    }

    static void after(Object world) {
        if (world == slow && active) {
            check(busy.compareAndSet(true, false), "missing start");
        }
    }

    private static void check(boolean ok, String detail) {
        if (!ok) {
            throw new AssertionError(detail + " t=" + ticks + " stage=" + testStage);
        }
    }

    private static void input(int age) {
        if (waiting != null && !waiting.isDone()) {
            return;
        }
        if (waiting != null) {
            waiting.join();
            waiting = null;
        }
        if (age < 4) {
            return;
        }
        switch (testStage) {
            case 0 -> {
                owner.incoming(new ServerboundMovePlayerPacket.Pos(origin.x + .1, origin.y, origin.z, true));
                owner.incoming(new ServerboundSetCarriedItemPacket(1));
                packetsSent += 2;
                owner.interact(target.below());
                audit(() -> {
                    check(Math.abs(owner.player.getX() - origin.x - .1) < .02, "movement");
                    check(owner.player.getMainHandItem().isEmpty() && slow.getBlockState(target).is(Blocks.CHEST), "placement");
                    ((Container)slow.getBlockEntity(target)).setItem(0, new ItemStack(Items.IRON_INGOT, 4));
                });
            }
            case 1 -> {
                owner.interact(target);
                guest.interact(target);
                audit(() -> {
                    owner.menu();
                    guest.menu();
                });
            }
            case 2 -> {
                var winner = turns % 2 == 0 ? owner : guest;
                var other = winner == owner ? guest : owner;
                winner.click(true);
                other.click(true);
                audit(() -> {
                    winner.menu();
                    other.menu();
                    check(winner.player.containerMenu.getCarried().getCount() == 4
                        && other.player.containerMenu.getCarried().isEmpty() && items(slow, target) == 0, "duplicate item");
                });
            }
            case 3 -> {
                (turns % 2 == 0 ? owner : guest).click(false);
                audit(() -> {
                    owner.menu();
                    guest.menu();
                    check(owner.player.containerMenu.getCarried().isEmpty() && guest.player.containerMenu.getCarried().isEmpty()
                        && items(slow, target) == 4, "put back");
                });
                turns++;
                if (turns < 3) {
                    testStage = 2;
                    return;
                }
            }
            case 4 -> {
                owner.incoming(new ServerboundContainerClosePacket(owner.window));
                guest.incoming(new ServerboundContainerClosePacket(guest.window));
                audit(() -> check(owner.player.containerMenu == owner.player.inventoryMenu
                    && guest.player.containerMenu == guest.player.inventoryMenu, "close"));
            }
            default -> {
                if (traffic && age >= 34 && age < 80 && age % 2 == 0) {
                    for (var player : List.of(owner, guest)) {
                        var context = new ServerPayloadContext(player.player.connection, ResourceLocation.parse("clock_probe:ui"));
                        int index = ++expectedSamples;
                        int slot = index % 6;
                        player.incoming(new ServerboundSetCarriedItemPacket(slot));
                        packetsSent++;
                        net.execute(() -> context.enqueueWork(() -> {
                            try {
                                check(slow.getServer().isSameThread() && !busy.get(), "mod burst overlap");
                                check(player.player.getInventory().selected == slot, "later slot overtook earlier task");
                                check(samples.incrementAndGet() == index, "mod order");
                            } catch (Throwable failure) {
                                error.compareAndSet(null, failure);
                            }
                        }));
                    }
                }
                if (age < 90 && age % 2 == 0) {
                    double dest = origin.x + (age % 4 == 0 ? .20 : .10);
                    owner.incoming(new ServerboundMovePlayerPacket.Pos(dest, origin.y, origin.z, true));
                    packetsSent++;
                }
                return;
            }
        }
        testStage++;
    }

    static void tick(MinecraftServer server) throws Exception {
        check(ticks < 470, "timeout");
        if (ticks == 8) {
            check(IndependentFactories.enabled() && FactoryPlayers.enabled() != joined, "flags");
            var registry = FactoryRuntime.require(server);
            key = registry.ensureOwned(actor);
            registry.invite(key, actor, invitee);
            registry.accept(key, invitee);
            slow = load(server, key);
        }
        if (ticks == 65) {
            if (sable) {
                IndependentFactories.acquire(slow);
                FactoryPhysics.assemble(server, slow);
                var loaded = SubLevelContainer.getContainer(slow).getAllSubLevels().getFirst().getPlot().getLoadedChunks();
                check(loaded.size() == 1, "expected single plot chunk");
                shipChunk = loaded.iterator().next().getChunk().getPos();
            }
            owner = new Client();
            guest = new Client();
            owner.login(server, actor, "ClockOwner", new BlockPos(6, 142, 4));
            guest.login(server, invitee, "ClockFriend", new BlockPos(2, 142, 4));
            origin = owner.player.position();
            target = owner.player.blockPosition().east(2);
            slow.setBlockAndUpdate(target.below(), Blocks.STONE.defaultBlockState());
            slow.setBlockAndUpdate(target, Blocks.AIR.defaultBlockState());
            slow.setBlockAndUpdate(target.above(), Blocks.AIR.defaultBlockState());
            owner.player.getInventory().setItem(1, new ItemStack(Items.CHEST));
            owner.player.getInventory().setItem(2, DimParallelMod.SPACETIME_GEAR.toStack());
            active = true;
            log("OCCUPIED entered mode=" + mode);
        }
        if (ticks < 145) {
            return;
        }
        if (ticks == 145) {
            IndependentFactories.acquire(slow);
            if (sable) {
                if (ModList.get().isLoaded("sablebettertps")) {
                    TrackingPurgeProbe.verify(slow);
                }
                broadcast(false);
            }
            clockStart = slow.getGameTime();
            phaseStart = ticks;
            starts = owner.ticksSeen;
            start = lastSample = System.nanoTime();
            measuring = true;
            return;
        }
        int age = ticks - phaseStart;
        if (measuring) {
            long now = System.nanoTime();
            gaps.add(now - lastSample);
            lastSample = now;
            if (busy.get()) {
                overlaps++;
            }
            input(age);
            peakQueue = Math.max(peakQueue, FactoryPlayers.pendingInputs(slow));
            if (age == 82) {
                owner.incoming(new ServerboundChatCommandPacket("factory stats"));
            }
            if (age >= 100) {
                measuring = false;
                IndependentFactories.acquire(slow);
                gaps.sort(Long::compare);
                log(String.format(Locale.ROOT, "OCCUPIED result main=%d factory=%d connections=%d gameplay=%s mainTPS=%.2f factoryTPS=%.2f p95=%.2f overlaps=%d waits=%d workerPackets=%d mainPackets=%d",
                    age, updates.get(), owner.ticksSeen - starts, gameTicks, age * 1e9 / (now - start),
                    updates.get() * 1e9 / (now - start), gaps.get(94) / 1e6, overlaps, totalWaits, workerInputs.get(), mainInputs.get()));
                check(owner.ticksSeen - starts == age, "connection pacing");
                check(slow.getGameTime() - clockStart == updates.get(), "clock jump");
                check(Math.abs(gameTicks.get() - 2 * updates.get()) <= 2, "gameplay pacing");
                check(testStage == 5 && waiting == null && turns == 3, "unfinished interaction");
                check(items(slow, target) == 4, "inventory total");
                check(joined ? overlaps == 0 : overlaps > 25, "no overlap");
            }
            return;
        }
        if (age == 110) {
            IndependentFactories.acquire(slow);
            check(owner.isConnected() && guest.isConnected() && accepted == 6, "connections");
            check(chunks > 0 && chunks == watches, "chunk tracking " + chunks + "/" + watches);
            if (sable) {
                check(owner.shipChunks.get() == 1 && guest.shipChunks.get() == 1, "plot chunk delivery");
                log("OCCUPIED PLOT owner=" + owner.shipChunks + " guest=" + guest.shipChunks);
            }
            log("OCCUPIED queue peak=" + peakQueue + " pending=" + FactoryPlayers.pendingInputs(slow) + " views=" + stats
                + " ordered=" + samples + " expected=" + expectedSamples);
            check(samples.get() == expectedSamples && stats == 1 && FactoryPlayers.pendingInputs(slow) == 0, "input backlog");
            check(packetsSent == mainInputs.get() + workerInputs.get(), "delivery count sent=" + packetsSent);
            check(joined ? workerInputs.get() == 0 : workerInputs.get() > 10, "wrong delivery thread");
            check(audits == 9, "payload ordering");
            check(worldTimes >= 8, "missing world clocks " + worldTimes);
            log("OCCUPIED PASS sameSlot=" + turns + " audits=" + audits + " chunks=" + chunks
                + " events=" + watches + " sent=" + packetsSent + " received=" + (mainInputs.get() + workerInputs.get())
                + " times=" + worldTimes);
            if (joined) {
                finish(server);
            } else if (freeze) {
                // The packet is on the server event loop before the command changes the scheduler.
                net.submit(() -> owner.receive(new ServerboundSetCarriedItemPacket(5))).get(3,
                    java.util.concurrent.TimeUnit.SECONDS);
                server.tickRateManager().setFrozen(true);
            } else {
                if (traffic) {
                    check(expectedSamples >= 40, "incomplete traffic phase");
                }
                useGear();
            }
        } else if (handoff) {
            transfer(server);
        } else if (freeze && age > 110) {
            if (age == 113) {
                check(!IndependentFactories.busy(slow) && !FactoryPlayers.handlesConnection(owner.player.connection),
                    "player still in background during freeze");
                check(owner.player.getInventory().selected == 5, "packet lost during freeze");
                pausedClock = slow.getGameTime();
            } else if (age == 119) {
                check(pausedClock == slow.getGameTime(), "advanced while frozen");
                server.tickRateManager().setFrozen(false);
            } else if (age == 126) {
                IndependentFactories.acquire(slow);
                check(slow.getGameTime() > pausedClock && FactoryPlayers.handlesConnection(owner.player.connection),
                    "session did not resume");
                log("OCCUPIED FREEZE accepted=true paused=true resumed=true");
                useGear();
            }
        }
    }

    private static void broadcast(boolean afterExit) {
        DimensionTickCoordinator.onIdleLevel(slow, () -> {
            check(DimensionTickCoordinator.isParallelThread(), "tracking worker");
            var container = (ServerSubLevelContainer)SubLevelContainer.getContainer(slow);
            var ship = (ServerSubLevel)container.getAllSubLevels().getFirst();
            var trackers = ship.getTrackingPlayers();
            check(trackers.contains(invitee) && (afterExit || trackers.contains(actor)), "missing resident tracker");
            // Recreate a delayed removal packet to a UUID that has just changed dimensions.
            boolean inserted = afterExit && !trackers.contains(actor) && trackers.add(actor);
            try {
                var recipients = container.getPlayersTracking(shipChunk);
                check(recipients.size() == (afterExit ? 1 : 2) && recipients.contains(guest.player)
                    && recipients.contains(owner.player) != afterExit, "wrong plot chunk recipients " + recipients);
                container.trackingSystem().serverWidePlayerSink(ship)
                    .sendPacket(new ClientboundSystemChatPacket(Component.literal(marker), false));
            } finally {
                if (inserted) {
                    trackers.remove(actor);
                }
            }
            return null;
        });
        check(owner.broadcasts.get() == 1 && guest.broadcasts.get() == (afterExit ? 2 : 1), "wrong recipients");
        log("OCCUPIED TRACKING afterExit=" + afterExit + " owner=" + owner.broadcasts + " guest=" + guest.broadcasts);
    }

    private static void useGear() {
        handoff = true;
        owner.incoming(new ServerboundSetCarriedItemPacket(2));
        owner.incoming(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, ++owner.sequence, 0, 0));
    }

    private static void transfer(MinecraftServer server) {
        if (!flushed && tripStarted != 0 && ticks - tripStarted > 6 && busy.get()) {
            check(server.saveEverything(false, true, true), "save");
            check(!busy.get() && saveBusy == 0 && items(slow, target) == 4, "save overlapped");
            flushed = true;
        }
        if (tripFinished == 0) {
            return;
        }
        if (!home) {
            check(flushed && tripFinished - tripStarted >= 40 && tripFinished - tripStarted < 55, "windup");
            owner.ack();
            check(owner.player.serverLevel() == server.overworld() && owner.player.blockPosition().equals(new BlockPos(6, 142, 4))
                && !FactoryPlayers.handlesConnection(owner.player.connection), "gear landing or stale binding");
            if (sable) {
                broadcast(true);
            }
            home = true;
            log("OCCUPIED gear windup=" + (tripFinished - tripStarted));
            return;
        }
        if (returned == null && busy.get() && ticks - tripFinished >= 6) {
            // An actual command-style teleport followed by queued work from the old connection binding.
            var context = new ServerPayloadContext(guest.player.connection, ResourceLocation.parse("clock_probe:transfer"));
            returned = new CompletableFuture<>();
            net.execute(() -> {
                try {
                    var exit = context.enqueueWork(() -> {
                        guest.player.teleportTo(server.overworld(), 2.5, 142, 4.5, java.util.Set.of(), 0, 0);
                        return true;
                    });
                    guest.receive(new ServerboundSetCarriedItemPacket(7));
                    stale = context.enqueueWork(ghosts::incrementAndGet);
                    exit.whenComplete((value, problem) -> {
                        if (problem != null || !Boolean.TRUE.equals(value)) {
                            returned.completeExceptionally(new AssertionError("exit failed", problem));
                        } else {
                            returned.complete(null);
                        }
                    });
                } catch (Throwable failure) {
                    returned.completeExceptionally(failure);
                }
            });
        }
        if (returned == null || !returned.isDone()) {
            return;
        }
        returned.join();
        if (!stale.isDone()) {
            return;
        }
        check(stale.isCancelled() && ghosts.get() == 0 && guest.player.getInventory().selected != 7, "stale input");
        guest.ack();
        check(guest.player.serverLevel() == server.overworld() && !FactoryPlayers.handlesConnection(guest.player.connection),
            "guest binding");
        handoff = false;
        IndependentFactories.acquire(slow);
        check(slow.players().isEmpty() && items(slow, target) == 4, "last exit or inventory");
        log("OCCUPIED HANDOFF windup=" + (tripFinished - tripStarted) + " saveBusy=" + saveBusy
            + " ghosts=" + ghosts + " cancelled=true home=true");
        finish(server);
    }

    private static void finish(MinecraftServer server) {
        active = false;
        owner.logout(server);
        guest.logout(server);
        net.shutdown();
        log("DONE");
        server.halt(false);
    }
}
