package cn.disy920.dimparallel_factory.core;

import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import com.mojang.logging.LogUtils;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.PacketListener;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundPaddleBoatPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.BlockItem;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * Per-connection handoff for occupied factories. Netty can only capture a binding.
 * The server admits inputs in normal server task order. Simulation and server
 * consume disjoint FIFO prefixes, never concurrently. No global thread spoofing.
 */
public final class FactoryPlayers {
    private static final Map<ServerGamePacketListenerImpl, Session> PLAYERS = new ConcurrentHashMap<>();
    private static final Map<ServerLevel, Group> WORLDS = new ConcurrentHashMap<>();
    private static final ThreadLocal<Delivery> DELIVERY = new ThreadLocal<>();
    private static volatile MinecraftServer active;
    private static final Runnable IGNORE = () -> {};
    private static final BooleanSupplier MAIN = FactoryInputQueue.SERVER_ONLY;
    private static final BooleanSupplier LOCAL = () -> true;
    private static final int INPUT_BUDGET = 128;
    private static final int SERVER_BATCH = 16;
    private static final long SERVER_NANOS = 500_000L;

    private FactoryPlayers() {}

    private record Delivery(Session session, Packet<?> packet) {}

    private static final class Session {
        final Group group;
        final ServerPlayer player;
        final ServerGamePacketListenerImpl listener;
        boolean ticking;
        boolean overloaded;

        Session(Group group, ServerPlayer player) {
            this.group = group;
            this.player = player;
            this.listener = player.connection;
        }

        boolean current() {
            return PLAYERS.get(listener) == this && listener.player == player && player.connection == listener
                && player.serverLevel() == group.world && listener.isAcceptingMessages();
        }

        void remove() {
            if (PLAYERS.remove(listener, this)) {
                group.sessions.remove(listener);
                group.queue.discard(this);
            }
        }

        void admit(BooleanSupplier local, Runnable task, Runnable discard) {
            // Never inspect mutable player state from the server while a simulation owns it.
            if (PLAYERS.get(listener) != this || group.closing || overloaded || !listener.isAcceptingMessages()) {
                discard.run();
                return;
            }
            if (group.joined) {
                // It is still the same connection, player and world. A freeze, sprint or a new
                // synchronous stock link can switch schedulers after Netty captured this session.
                IndependentFactories.acquire(group.world);
                if (current()) {
                    task.run();
                } else {
                    discard.run();
                }
                return;
            }
            if (!group.queue.offer(this, local, () -> {
                if (current()) {
                    task.run();
                } else {
                    discard.run();
                }
            }, discard)) {
                // Disconnect only after the world has finished. Disconnect may save and remove the player.
                overloaded = true;
                discard.run();
            }
        }

        /** Vanilla connection maintenance stays live at 20 TPS. Gameplay advances on world completion. */
        void finishTick() {
            if (!current()) {
                return;
            }
            ticking = true;
            try {
                listener.tick();
                if (current()) {
                    listener.chunkSender.sendNextChunks(player);
                }
            } finally {
                ticking = false;
            }
        }
    }

    private static final class Group {
        final ServerLevel world;
        final FactoryInputQueue<Session> queue = new FactoryInputQueue<>(256, 4096);
        // Server only. Workers never enumerate player-list entries belonging to another level.
        final Map<ServerGamePacketListenerImpl, Session> sessions = new IdentityHashMap<>();
        boolean ready;
        boolean joined;
        boolean settling;
        boolean closing;
        Runnable timeSync;

        Group(ServerLevel world) {
            this.world = world;
        }

        void bind() {
            joined = false;
            for (var player : world.players()) {
                var listener = player.connection;
                Session existing = PLAYERS.get(listener);
                if (existing != null && (existing.group != this || existing.player != player)) {
                    existing.remove();
                    existing = null;
                }
                if (existing == null) {
                    var binding = new Session(this, player);
                    sessions.put(listener, binding);
                    PLAYERS.put(listener, binding);
                }
            }
        }

        void settle(boolean handoff) {
            if (settling || IndependentFactories.busy(world)) {
                return;
            }
            settling = true;
            try {
                boolean update = ready;
                ready = false;
                var players = List.copyOf(sessions.values());
                for (var binding : players) {
                    if (binding.overloaded && binding.current()) {
                        binding.remove();
                        binding.listener.disconnect(Component.translatable("disconnect.spam"));
                    }
                }
                if (handoff) {
                    queue.drain(FactoryInputQueue.Turn.HANDOFF, Integer.MAX_VALUE);
                } else if (queue.size() != 0) {
                    long started = System.nanoTime();
                    queue.drain(FactoryInputQueue.Turn.SERVER, SERVER_BATCH, () -> System.nanoTime() - started >= SERVER_NANOS);
                }
                if (timeSync != null) {
                    var action = timeSync;
                    timeSync = null;
                    action.run();
                }
                for (var binding : players) {
                    if (!binding.current()) {
                        binding.remove();
                    } else if (update) {
                        binding.finishTick();
                    }
                }
            } finally {
                settling = false;
                unregisterIfEmpty();
            }
        }

        void unregisterIfEmpty() {
            if (sessions.isEmpty()) {
                WORLDS.remove(world, this);
                timeSync = null;
            }
        }

        void pause() {
            if (!joined) {
                settle(true);
                joined = true;
            }
        }

        void close() {
            if (closing) {
                return;
            }
            closing = true;
            try {
                settle(true);
            } finally {
                WORLDS.remove(world, this);
                List.copyOf(sessions.values()).forEach(Session::remove);
            }
        }
    }

    static void start(MinecraftServer server) {
        if (DimParallelConfig.independentPlayerTicks) {
            active = server;
            LogUtils.getLogger().info("[factory-clock] Independent player ticks enabled (experimental)");
        }
    }

    public static boolean enabled() {
        return active != null;
    }

    public static int pendingInputs(ServerLevel level) {
        var group = WORLDS.get(level);
        return group == null ? 0 : group.queue.size();
    }

    /** Unknown server-side player implementations keep the joined scheduler. */
    static boolean supported(ServerLevel level) {
        var server = active;
        if (server == null || level.getServer() != server) {
            return false;
        }
        for (var player : level.players()) {
            if (player.getClass() != ServerPlayer.class || player.connection == null
                    || player.connection.player != player || !player.connection.isAcceptingMessages()
                    || server.getPlayerList().getPlayer(player.getUUID()) != player) {
                return false;
            }
        }
        return true;
    }

    static void bind(ServerLevel level) {
        if (active == null) {
            return;
        }
        if (level.players().isEmpty()) {
            var old = WORLDS.get(level);
            if (old != null) {
                old.close();
            }
            return;
        }
        WORLDS.computeIfAbsent(level, Group::new).bind();
    }

    static void join(ServerLevel level) {
        if (active != null) {
            var group = WORLDS.get(level);
            if (group != null) {
                group.pause();
            }
        }
    }

    /** Only called at a server-owned boundary, never while iterating a live level's entities. */
    static void settleReady(boolean handoff) {
        if (active != null) {
            for (var group : List.copyOf(WORLDS.values())) {
                if (handoff || group.ready) {
                    group.settle(handoff);
                }
            }
        }
    }

    static void settle(ServerLevel level) {
        if (active != null) {
            var group = WORLDS.get(level);
            if (group != null && group.ready) {
                group.settle(false);
            }
        }
    }

    static void shutdown() {
        if (active != null) {
            List.copyOf(WORLDS.values()).forEach(Group::close);
            PLAYERS.clear();
            active = null;
        }
    }

    /** Called on the owning factory worker only, immediately around its level tick. */
    static void applyLocal(ServerLevel level, boolean finished) {
        if (active == null) {
            return;
        }
        var group = WORLDS.get(level);
        if (group != null) {
            group.queue.drain(FactoryInputQueue.Turn.SIMULATION, INPUT_BUDGET);
            if (finished) {
                IndependentFactories.publish(() -> group.ready = true);
            }
        }
    }

    private static Session session(PacketListener listener) {
        if (active == null || !(listener instanceof ServerGamePacketListenerImpl game)) {
            return null;
        }
        return PLAYERS.get(game);
    }

    private static BooleanSupplier route(ServerPlayer player, Packet<?> packet) {
        if (packet instanceof ServerboundContainerClickPacket || packet instanceof ServerboundContainerClosePacket
                || packet instanceof ServerboundUseItemOnPacket || packet instanceof ServerboundPlayerActionPacket) {
            return () -> local(player, packet);
        }
        boolean movement = packet instanceof ServerboundMovePlayerPacket || packet instanceof ServerboundMoveVehiclePacket
            || packet instanceof ServerboundPlayerInputPacket || packet instanceof ServerboundPaddleBoatPacket
            || packet instanceof ServerboundPlayerCommandPacket || packet instanceof ServerboundSetCarriedItemPacket
            || packet instanceof ServerboundSwingPacket;
        return movement ? LOCAL : MAIN;
    }

    private static boolean local(ServerPlayer player, Packet<?> packet) {
        if (packet instanceof ServerboundContainerClickPacket || packet instanceof ServerboundContainerClosePacket) {
            // A mod menu can span multiple worlds. Do not run its custom callbacks on a worker.
            if (player.containerMenu instanceof ChestMenu chest
                    && !chest.getContainer().getClass().getPackageName().startsWith("net.minecraft.")) {
                return false;
            }
            return player.containerMenu.getClass().getPackageName().equals("net.minecraft.world.inventory");
        }
        if (packet instanceof ServerboundUseItemOnPacket use) {
            var held = player.getItemInHand(use.getHand());
            if (!held.isEmpty() && (!(held.getItem() instanceof BlockItem)
                    || !BuiltInRegistries.ITEM.getKey(held.getItem()).getNamespace().equals("minecraft"))) {
                return false;
            }
            return vanillaBlock(player, use.getHitResult().getBlockPos());
        }
        if (packet instanceof ServerboundPlayerActionPacket action) {
            var hand = player.getMainHandItem();
            if (!hand.isEmpty() && !"minecraft".equals(BuiltInRegistries.ITEM.getKey(hand.getItem()).getNamespace())) {
                return false;
            }
            // Drops, swaps, releasing a held item and entity interactions can invoke arbitrary mod handlers.
            return switch (action.getAction()) {
                case START_DESTROY_BLOCK, ABORT_DESTROY_BLOCK, STOP_DESTROY_BLOCK -> vanillaBlock(player, action.getPos());
                default -> false;
            };
        }
        return false;
    }

    private static boolean vanillaBlock(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        return player.canInteractWithBlock(pos, 1.0) && level.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
            && "minecraft".equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).getNamespace());
    }

    /** Retain PacketUtils' own shouldHandleMessage, disconnect and exception handling. */
    public static Runnable ordered(PacketListener listener, Packet<?> packet, Runnable vanilla) {
        var binding = session(listener);
        if (binding == null) {
            return vanilla;
        }
        return () -> binding.admit(route(binding.player, packet), () -> {
            var previous = DELIVERY.get();
            DELIVERY.set(new Delivery(binding, packet));
            try {
                vanilla.run();
            } finally {
                if (previous == null) {
                    DELIVERY.remove();
                } else {
                    DELIVERY.set(previous);
                }
            }
        }, IGNORE);
    }

    /** Permit exactly this packet on exactly its assigned worker. Direct server calls are exceptional accesses. */
    public static boolean handling(PacketListener listener, Packet<?> packet, Object loop) {
        var server = active;
        if (server == null || loop != server) {
            return false;
        }
        var binding = session(listener);
        if (binding == null) {
            return false;
        }
        var delivered = DELIVERY.get();
        if (delivered != null && delivered.session == binding && delivered.packet == packet) {
            return IndependentFactories.independentWorker()
                && DimensionTickCoordinator.getCurrentDimension() == binding.group.world;
        }
        if (Thread.currentThread() == server.getRunningThread()) {
            IndependentFactories.acquire(binding.group.world);
            binding.group.settle(true);
        }
        return false;
    }

    /** Asynchronous payloads retain their main-thread contract and share FIFO order with vanilla clicks. */
    public static <T> CompletableFuture<T> payload(PacketListener listener, ResourceLocation id, Supplier<T> task) {
        var binding = session(listener);
        if (binding == null) {
            return null;
        }
        var server = binding.group.world.getServer();
        if (Thread.currentThread() == server.getRunningThread()) {
            // Nested enqueueWork in an already-dispatched handler must run immediately.
            IndependentFactories.acquire(binding.group.world);
            return null;
        }
        var result = new CompletableFuture<T>();
        var guarded = NetworkRegistry.guard(result, id);
        Runnable action = () -> {
            if (guarded.isDone()) {
                return;
            }
            try {
                result.complete(task.get());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        };
        if (IndependentFactories.independentWorker()) {
            // A handler inside this simulation may immediately wait for the result. Waiting for a
            // future queued behind the same simulation would deadlock. Yield only this world.
            if (DimensionTickCoordinator.getCurrentDimension() != binding.group.world) {
                guarded.cancel(false);
            } else {
                server.executeBlocking(() -> {
                    if (binding.current()) {
                        action.run();
                    } else {
                        guarded.cancel(false);
                    }
                });
            }
        } else {
            // Cancel the returned stage itself, so a normal transfer does not report a handler error.
            server.executeIfPossible(() -> binding.admit(MAIN, action, () -> guarded.cancel(false)));
        }
        return guarded;
    }

    public static Runnable command(PacketListener listener, Runnable action) {
        var binding = session(listener);
        return binding == null ? action : () -> binding.admit(MAIN, action, IGNORE);
    }

    /** Text filtering may outlive the world or even the ServerPlayer instance that submitted it. */
    public static <T> Consumer<T> filtered(PacketListener listener, Consumer<T> action) {
        var binding = session(listener);
        return binding == null ? action : value -> binding.admit(MAIN, () -> action.accept(value), IGNORE);
    }

    /** Called before replacing, disconnecting or transferring a player. */
    public static void release(ServerPlayer player) {
        var server = active;
        if (server == null || Thread.currentThread() != server.getRunningThread() || player.connection == null) {
            return;
        }
        var binding = PLAYERS.get(player.connection);
        if (binding != null && binding.player == player) {
            IndependentFactories.acquire(binding.group.world);
            binding.remove();
            binding.group.unregisterIfEmpty();
        }
    }

    /** Do not let a delayed callback act on a new player object or a different world. */
    public static boolean deferSend(PacketListener listener, Packet<?> packet, PacketSendListener callback) {
        if (active == null || !IndependentFactories.independentWorker() || packet.isTerminal()) {
            return false;
        }
        var binding = session(listener);
        if (binding == null || binding.group.world != DimensionTickCoordinator.getCurrentDimension()) {
            return false;
        }
        IndependentFactories.publish(() -> {
            if (binding.current()) {
                binding.listener.send(packet, callback);
            }
        });
        return true;
    }

    public static boolean deferDisconnect(PacketListener listener, Runnable action) {
        if (active == null || !IndependentFactories.independentWorker()) {
            return false;
        }
        var binding = session(listener);
        if (binding == null) {
            return false;
        }
        IndependentFactories.publish(() -> {
            if (binding.current()) {
                action.run();
            }
        });
        return true;
    }

    public static boolean handlesConnection(ServerGamePacketListenerImpl listener) {
        var binding = session(listener);
        return binding != null && !binding.group.joined && !binding.ticking;
    }

    public static boolean deferTime(ServerLevel level, Runnable action) {
        if (active != null) {
            var group = WORLDS.get(level);
            if (group != null && IndependentFactories.busy(level)) {
                group.timeSync = action;
                return true;
            }
        }
        return false;
    }
}
