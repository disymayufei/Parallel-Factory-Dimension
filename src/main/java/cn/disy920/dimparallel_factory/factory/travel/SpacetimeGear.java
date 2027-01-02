package cn.disy920.dimparallel_factory.factory.travel;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.console.ConsoleSnapshot;
import cn.disy920.dimparallel_factory.factory.console.FactoryConsole;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public final class SpacetimeGear extends Item {
    public static final int WINDUP_TICKS = 40;
    private record Trip(UUID id, ServerPlayer player, ServerLevel origin, int started, String destination, SpacetimeGear gear) {}
    private record Choice(UUID token, net.minecraft.resources.ResourceKey<Level> origin, InteractionHand hand, SpacetimeGear gear) {}
    // 普通齿轮和创造齿轮共用每位玩家的目的地选择，同一玩家同时只能进行一次传送。
    private static final Map<ServerPlayer, Choice> choices = new java.util.WeakHashMap<>();
    private static final Map<UUID, Trip> pending = new HashMap<>();
    private final boolean creativeOnly;

    public SpacetimeGear() { this(false); }

    public SpacetimeGear(boolean creativeOnly) {
        super(new Properties().stacksTo(1));
        this.creativeOnly = creativeOnly;
    }

    private boolean permitted(ServerPlayer p) {
        return !creativeOnly || (p.isCreative() && p.hasPermissions(2));
    }

    private static void explainRestriction(ServerPlayer p) {
        p.displayClientMessage(Component.translatable("message.dimparallel_factory.creative_gear_restricted"), true);
    }

    public static boolean holdsUsableGear(ServerPlayer p, boolean mainHandOnly) {
        Item main = p.getMainHandItem().getItem();
        if (main instanceof SpacetimeGear gear && gear.permitted(p)) {
            return true;
        }
        Item off = p.getOffhandItem().getItem();
        if (!mainHandOnly && off instanceof SpacetimeGear gear && gear.permitted(p)) {
            return true;
        }
        if (mainHandOnly && main instanceof SpacetimeGear) {
            explainRestriction(p);
        }
        return false;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer traveler) {
            if (!permitted(traveler)) {
                explainRestriction(traveler);
                return InteractionResultHolder.fail(stack);
            }
            if (!DimensionTickCoordinator.serverFeaturesEnabled()) {
                traveler.displayClientMessage(Component.literal("请在模组设置中开启单人世界功能，重新进入世界后使用。"), true);
                return InteractionResultHolder.fail(stack);
            }
            if (traveler.getCooldowns().isOnCooldown(this) || pending.containsKey(traveler.getUUID())) {
                return InteractionResultHolder.fail(stack);
            }
            if (traveler.serverLevel().getChunkSource().getGenerator() instanceof FactoryChunkGenerator) {
                start(traveler, null);
            } else {
                var service = FactoryRuntime.require(traveler.serverLevel().getServer());
                try { service.ensureOwned(traveler.getUUID()); }
                catch (java.io.IOException e) {
                    traveler.sendSystemMessage(Component.literal("工厂分配失败：" + e.getMessage()));
                    return InteractionResultHolder.fail(stack);
                }
                String dest = FactoryConsole.destination(traveler);
                if (FactoryConsole.mayTravel(service,dest,traveler.getUUID(),creativeOnly)) {
                    start(traveler,dest);
                } else if (net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(traveler.connection,ConsoleSnapshot.TYPE.id())) {
                    var choice = new Choice(UUID.randomUUID(),level.dimension(),hand,this);
                    choices.put(traveler,choice);
                    FactoryConsole.sendPicker(traveler,choice.token().toString(),creativeOnly);
                } else {
                    traveler.sendSystemMessage(Component.literal("请更新客户端的工厂模组以选择传送地。"));
                }
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    public static void choose(ServerPlayer p, String id, String token) {
        var choice = choices.get(p);
        if (choice == null || !choice.token().toString().equals(token) || p.level().dimension() != choice.origin()
                || !p.getItemInHand(choice.hand()).is(choice.gear()) || pending.containsKey(p.getUUID()) || p.getCooldowns().isOnCooldown(choice.gear())) {
            throw new IllegalStateException("请重新使用时空齿轮选择目的地");
        }
        if (!choice.gear().permitted(p)) { explainRestriction(p); return; }
        if (!FactoryConsole.mayTravel(FactoryRuntime.require(p.serverLevel().getServer()),id,p.getUUID(),choice.gear().creativeOnly)) {
            throw new SecurityException("该目的地已无权进入");
        }
        choice.gear().start(p,id);
    }

    private void start(ServerPlayer player, String destination) {
        choices.remove(player);
        var trip = new Trip(UUID.randomUUID(),player,player.serverLevel(),player.serverLevel().getServer().getTickCount(),destination,this);
        pending.put(player.getUUID(),trip);
        player.getCooldowns().addCooldown(this,WINDUP_TICKS);
        new GearTripStatus(trip.id(), GearTripStatus.Phase.STARTED).send(player);
    }

    // 蓄力期间不读取正在更新的玩家。到期后只等出发维度交还玩家，再获取目标维度。
    public static void finishTrips(MinecraftServer server) {
        var iterator = pending.values().iterator();
        while (iterator.hasNext()) {
            var trip = iterator.next();
            var player = trip.player();
            if (server.getTickCount() - trip.started() < WINDUP_TICKS && IndependentFactories.busy(trip.origin())) {
                continue;
            }
            if (IndependentFactories.deferWhileBusy(trip.origin())) {
                continue;
            }
            if (server.getPlayerList().getPlayer(player.getUUID()) != player || !player.isAlive()
                    || player.serverLevel() != trip.origin() || !player.connection.isAcceptingMessages()) {
                iterator.remove();
                new GearTripStatus(trip.id(), GearTripStatus.Phase.FAILED).send(player);
                continue;
            }
            if (server.getTickCount() - trip.started() < WINDUP_TICKS) {
                continue;
            }
            iterator.remove();
            if (!trip.gear().permitted(player)) {
                explainRestriction(player);
                new GearTripStatus(trip.id(), GearTripStatus.Phase.FAILED).send(player);
                continue;
            }
            var result = GearTripStatus.Phase.FAILED;
            try {
                int moved = trip.origin().getChunkSource().getGenerator() instanceof FactoryChunkGenerator
                    ? FactoryTravel.leave(player) : FactoryTravel.enter(player,net.minecraft.resources.ResourceLocation.parse(trip.destination()),trip.gear().creativeOnly);
                if (moved == 1) {
                    result = GearTripStatus.Phase.SUCCEEDED;
                }
            } finally {
                new GearTripStatus(trip.id(), result).send(player);
            }
        }
    }

    public static void clearTrips() { pending.clear(); choices.clear(); }
}
