package cn.disy920.dimparallel_factory.factory.permission;

import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.travel.FactoryPortals;
import cn.disy920.dimparallel_factory.item.BiomassCapsule;
import cn.disy920.dimparallel_factory.mixin.CreateDeployerOwnerAccessor;
import cn.disy920.dimparallel_factory.mixin.ExplosionDamageSourceAccessor;
import cn.disy920.dimparallel_factory.factory.performance.FactoryExplosionWork;
import cn.disy920.dimparallel_factory.mixin.ProjectileOwnerAccessor;

import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.InteractionResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDestroyBlockEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent.SpawnPlacementCheck;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.neoforged.neoforge.common.util.TriState;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.AbstractGolem;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.item.MinecartItem;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import net.neoforged.bus.api.EventPriority;
import net.minecraft.world.level.portal.DimensionTransition;
import org.jetbrains.annotations.Nullable;

/** 对已实现的工厂保护规则执行服务端检查。 */
public final class FactoryProtection {
    private static boolean deniesNaturalSpawn(ServerLevelAccessor level, MobSpawnType reason, MobCategory category) {
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) {
            return false;
        }
        String permission = category == MobCategory.MONSTER
            ? FactoryPermissions.NATURAL_MONSTER_SPAWN : FactoryPermissions.NATURAL_CREATURE_SPAWN;
        return !permitsEnvironment(level.getLevel(), permission);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onSpawnPlacement(SpawnPlacementCheck event) {
        if (deniesNaturalSpawn(event.getLevel(), event.getSpawnType(), event.getEntityType().getCategory())) {
            event.setResult(SpawnPlacementCheck.Result.FAIL);
        }
    }

    // 部分自然生成逻辑会跳过放置检查，直接执行生物生成的最后一步。
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public void onFinalizeSpawn(FinalizeSpawnEvent event) {
        if (deniesNaturalSpawn(event.getLevel(), event.getSpawnType(), event.getEntity().getType().getCategory())) {
            event.setSpawnCancelled(true);
        }
    }

    /** 权限变更后关闭玩家已打开的菜单，再次打开时重新校验访问权限。 */
    public static void closeMenusAfterChange(net.minecraft.server.MinecraftServer server, String dimension, @Nullable UUID target) {
        var owner = FactoryRuntime.require(server).ownerOf(dimension);
        for (ServerPlayer player : java.util.List.copyOf(server.getPlayerList().getPlayers())) {
            if (target != null && !target.equals(player.getUUID())) {
                continue;
            }
            if (player.hasPermissions(2) || owner.filter(player.getUUID()::equals).isPresent()) {
                continue;
            }
            if (!player.serverLevel().dimension().location().toString().equals(dimension)) {
                continue;
            }
            if (player.containerMenu != player.inventoryMenu) {
                player.closeContainer();
            }
        }
    }

    /** 重生不会触发常规的跨维度传送事件。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onRespawnPosition(PlayerRespawnPositionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ServerLevel target = event.getDimensionTransition().newLevel();
        if (!(target.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)) {
            return;
        }
        if (permitted(target, player, "teleport") && permitted(target, player, "move")) {
            return;
        }
        event.setDimensionTransition(new DimensionTransition(player.getServer().overworld(), player,
            DimensionTransition.DO_NOTHING));
        // 临时限制访问时，保留玩家已保存的床重生点。
        event.setCopyOriginalSpawnPosition(true);
    }

    @SubscribeEvent
    public void onPlayerTick(PlayerTickEvent.Post event) {
        if (!cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()
                || !(player.serverLevel().getChunkSource().getGenerator() instanceof FactoryChunkGenerator)
                || player.tickCount % 10 != 0 || !permitsEnvironment(player.serverLevel(), "glowing")) {
            return;
        }
        player.addEffect(new MobEffectInstance(MobEffects.GLOWING, 15, 1, false, false, false));
    }

    @SubscribeEvent
    public void onBossDestroyBlock(LivingDestroyBlockEvent event) {
        var entity = event.getEntity();
        String permission = entity instanceof WitherBoss ? "wither_destroy"
            : entity instanceof EnderDragon ? "dragon_destroy" : null;
        if (permission != null && !permitsEnvironment(entity.level(), permission)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onExplosionStart(ExplosionEvent.Start event) {
        if (event.getLevel() instanceof ServerLevel level && FactoryExplosionWork.applies(level)) {
            var explosion = event.getExplosion();
            var pos = explosion.center();
            if (FactoryExplosionWork.radius(explosion.radius()) == 0 || !FactoryExplosionWork.validPoint(pos.x, pos.y, pos.z)) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public void onExplosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level) || permitted(level, null, "explosion")) {
            return;
        }
        event.getAffectedBlocks().clear();
        if (((ExplosionDamageSourceAccessor) event.getExplosion()).dimparallel_factory$getDamageSource() instanceof BlazeHeartDropDamage) {
            event.getAffectedEntities().removeIf(entity -> !(entity instanceof ItemEntity));
        } else {
            event.getAffectedEntities().clear();
        }
    }

    /** 保留原有伤害类型和来源，使依赖爆炸伤害的物品和配方仍能识别它。 */
    public static final class BlazeHeartDropDamage extends DamageSource {
        public BlazeHeartDropDamage(DamageSource original) {
            super(original.typeHolder(), original.getDirectEntity(), original.getEntity(), original.sourcePositionRaw());
        }
    }

    public static boolean allowBlazeHeartDropDamage(Projectile pearl) {
        if (!(pearl.level() instanceof ServerLevel level) || permitted(level, null, "explosion")) {
            return false;
        }
        Entity owner = pearl.getOwner();
        if (owner != null) {
            return permitted(level, owner, "pickup_item");
        }
        UUID ownerId = ((ProjectileOwnerAccessor) pearl).dimparallel_factory$getOwnerUUID();
        // 没有所有者的弹射物可能来自发射器。投掷者即使已卸载，弹射物仍会保留其所有者 ID。
        return ownerId == null || FactoryRuntime.require(level.getServer()).permits(true,
            level.dimension().location().toString(), ownerId, "pickup_item", false);
    }

    @SubscribeEvent
    public void onTrample(BlockEvent.FarmlandTrampleEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!permitted(level, event.getEntity(), "farmland_destroy")) {
            event.setCanceled(true);
            notifyDenied(event.getEntity(), "踩踏耕地");
        }
    }

    @SubscribeEvent
    public void onUseItem(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        var item = event.getItemStack().getItem();
        String permission = null;
        if (item instanceof BucketItem bucket) {
            permission = bucket.content == Fluids.EMPTY ? "break_block" : "place_block";
        } else if (item instanceof FishingRodItem) {
            permission = "fish";
        } else if (item instanceof BowItem || item instanceof CrossbowItem || item instanceof TridentItem) {
            permission = "shoot";
        } else if (item instanceof BoatItem || item instanceof MinecartItem) {
            permission = "vehicle";
        }
        if (permission != null && !permitted(level, event.getEntity(), permission)) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
            notifyDenied(event.getEntity(), "使用物品（" + permission + "）");
        }
    }

    @SubscribeEvent
    public void onAttack(AttackEntityEvent event) {
        if (!(event.getTarget().level() instanceof ServerLevel level)) {
            return;
        }
        Entity actor = event.getEntity();
        String permission = attackPermission(event.getTarget());
        if (!permitted(level, permission.equals("pvp") ? null : actor, permission)) {
            event.setCanceled(true);
            notifyDenied(actor, "攻击实体（" + permission + "）");
        }
    }

    @SubscribeEvent
    public void onLivingDamage(LivingIncomingDamageEvent event) {
        Entity attacker = event.getSource().getEntity();
        if (!(attacker instanceof ServerPlayer) || !(event.getEntity().level() instanceof ServerLevel level)) {
            return;
        }
        String permission = attackPermission(event.getEntity());
        if (!permitted(level, permission.equals("pvp") ? null : attacker, permission)) {
            event.setCanceled(true);
            notifyDenied(attacker, "攻击实体（" + permission + "）");
        }
    }

    @SubscribeEvent
    public void onPickup(ItemEntityPickupEvent.Pre event) {
        if (!(event.getItemEntity().level() instanceof ServerLevel level)) {
            return;
        }
        if (!permitted(level, event.getPlayer(), "pickup_item")) {
            event.setCanPickup(TriState.FALSE);
            notifyDenied(event.getPlayer(), "拾取物品");
        }
    }

    @SubscribeEvent
    public void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (denyEntityInteraction(event.getEntity(), event.getTarget(), event.getItemStack())) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (denyEntityInteraction(event.getEntity(), event.getTarget(), event.getItemStack())) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
        }
    }

    private static boolean denyEntityInteraction(Player actor, Entity target, net.minecraft.world.item.ItemStack item) {
        if (!(target.level() instanceof ServerLevel level)
                || !(level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)) {
            return false;
        }
        for (String permission : FactoryEntityInteraction.required(target, item)) {
            if (!permitted(level, actor, permission)) {
                notifyDenied(actor, "操作实体（" + permission + "）");
                return true;
            }
        }
        return false;
    }

    private static String attackPermission(Entity target) {
        if (target instanceof Player) {
            return "pvp";
        }
        if (target instanceof ItemFrame) {
            return "item_frame";
        }
        if (target instanceof ArmorStand) {
            return "armor_stand";
        }
        if (target instanceof Boat || target instanceof AbstractMinecart) {
            return "vehicle";
        }
        if (target instanceof Villager) {
            return "attack_villager";
        }
        if (target instanceof Animal || target instanceof AbstractGolem || target instanceof Allay) {
            return "attack_animal";
        }
        if (target instanceof Enemy) {
            return "attack_monster";
        }
        return "attack_entity";
    }

    /** 处理装饰实体受到伤害的情况，这些实体的受伤逻辑会绕过生物伤害事件。 */
    public static boolean mayDamageDecoration(Entity target, net.minecraft.world.damagesource.DamageSource source) {
        if (!(target.level() instanceof ServerLevel level)) {
            return true;
        }
        Entity actor = source.getEntity();
        String permission = attackPermission(target);
        boolean allowed = permitted(level, actor, permission);
        if (!allowed) {
            notifyDenied(actor, "破坏实体（" + permission + "）");
        }
        return allowed;
    }

    public static boolean canPlayerPerform(ServerPlayer player, String permission) {
        return canPlayerPerformAt(player.serverLevel(), player, permission);
    }

    public static boolean canPlayerPerformAt(ServerLevel level, ServerPlayer player, String permission) {
        boolean allowed = permitted(level, player, permission);
        if (!allowed) {
            notifyDenied(player, "执行操作（" + permission + "）");
        }
        return allowed;
    }

    /** 环境行为没有对应的玩家，只能通过公共权限放行。 */
    public static boolean permitsEnvironment(net.minecraft.world.level.Level level, String permission) {
        return !(level instanceof ServerLevel serverLevel) || permitted(serverLevel, null, permission);
    }

    @SubscribeEvent
    public void onEnderPearl(EntityTeleportEvent.EnderPearl event) {
        if (event.getPearlEntity().level() instanceof ServerLevel destination
                && !canPlayerPerformAt(destination, event.getPlayer(), "teleport")) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onChorusFruit(EntityTeleportEvent.ChorusFruit event) {
        if (event.getEntityLiving() instanceof ServerPlayer player
                && !canPlayerPerformAt(player.serverLevel(), player, "teleport")) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onTravel(EntityTravelToDimensionEvent event) {
        if (event.getEntity().level() instanceof ServerLevel origin && FactoryPortals.inPortalContact()
                && FactoryPortals.disabledIn(origin.getServer().getLevel(event.getDimension()))) {
            event.setCanceled(true);
            return;
        }
        if (event.getEntity() instanceof WitherBoss wither && wither.level() instanceof ServerLevel source) {
            ServerLevel target = source.getServer().getLevel(event.getDimension());
            if (target != null && !permitsEnvironment(target, "wither_enter")) {
                event.setCanceled(true);
            }
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer) {
            return;
        }
        ServerLevel target = player.getServer().getLevel(event.getDimension());
        if (target != null && (!permitted(target, player, "teleport") || !permitted(target, player, "move"))) {
            event.setCanceled(true);
            notifyDenied(player, "进入");
        }
    }

    /** 关闭凋灵进入权限后，仅拦截新加入的凋灵，保留存档中已有的凋灵。 */
    @SubscribeEvent
    public void onWitherJoin(EntityJoinLevelEvent event) {
        if (!event.loadedFromDisk() && event.getEntity() instanceof WitherBoss
                && event.getLevel() instanceof ServerLevel level && !permitsEnvironment(level, "wither_enter")) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!permitted(level, event.getPlayer(), "break_block")) {
            event.setCanceled(true);
            notifyDenied(event.getPlayer(), "破坏方块");
        }
    }

    @SubscribeEvent
    public void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()
                && level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator
                && placesOutsideBorder(level.getWorldBorder(), event)) {
            event.setCanceled(true);
            if (event.getEntity() instanceof ServerPlayer player && player.connection != null) {
                player.displayClientMessage(Component.translatable("dimparallel_factory.factory.placement_outside_border"), true);
            }
            return;
        }
        if (FactoryWrenchPickup.isRemoval(event)) {
            if (!permitted(level, event.getEntity(), "break_block")) {
                event.setCanceled(true);
                notifyDenied(event.getEntity(), "破坏方块");
            }
            return;
        }
        if (!permitted(level, event.getEntity(), "place_block")) {
            event.setCanceled(true);
            notifyDenied(event.getEntity(), "放置方块");
        }
    }

    private static boolean placesOutsideBorder(net.minecraft.world.level.border.WorldBorder border,
            BlockEvent.EntityPlaceEvent event) {
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            for (var snapshot : multi.getReplacedBlockSnapshots()) {
                if (!border.isWithinBounds(snapshot.getPos())) {
                    return true;
                }
            }
            return false;
        }
        return !border.isWithinBounds(event.getPos());
    }

    @SubscribeEvent
    public void onUseBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)) {
            return;
        }
        var stack = event.getItemStack();
        if (!event.getEntity().isSpectator() && stack.getItem() instanceof BiomassCapsule && BiomassCapsule.isFilled(stack)) {
            // 此面只用于释放实体，本次交互不能同时打开下方的方块。
            event.setUseBlock(TriState.FALSE);
            if (!permitted(level, event.getEntity(), "use_entity")) {
                event.setCancellationResult(InteractionResult.FAIL);
                event.setCanceled(true);
                notifyDenied(event.getEntity(), "操作实体（use_entity）");
            }
            return;
        }
        var state = level.getBlockState(event.getPos());
        if (state.is(net.minecraft.world.level.block.Blocks.END_PORTAL_FRAME)
                && event.getItemStack().is(net.minecraft.world.item.Items.ENDER_EYE) && FactoryPortals.disabledIn(level)) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
            return;
        }
        boolean opensMenu = state.getMenuProvider(level, event.getPos()) != null;
        for (String permission : FactoryBlockInteraction.required(state, event.getItemStack(), opensMenu)) {
            if (!permitted(level, event.getEntity(), permission)) {
                // 原版 BlockItem 可以贴着受保护的可交互方块放置，而不触发该方块的使用逻辑。放置权限另行检查。
                if (event.getItemStack().getItem().getClass() == net.minecraft.world.item.BlockItem.class
                        && permitted(level, event.getEntity(), "place_block")) {
                    event.setUseBlock(TriState.FALSE);
                    return;
                }
                event.setCancellationResult(InteractionResult.FAIL);
                event.setCanceled(true);
                if (permission.equals("bind_terminal")) {
                    event.getEntity().displayClientMessage(Component.translatable("dimparallel_factory.freight.foreign_factory"), true);
                } else {
                    notifyDenied(event.getEntity(), "操作方块（" + permission + "）");
                }
                return;
            }
        }
    }

    private static boolean permitted(ServerLevel level, @Nullable Entity actor, String permission) {
        if (!cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()) {
            return true;
        }
        boolean factory = level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator;
        if (!factory) {
            return true;
        }
        if (actor instanceof FakePlayer fakePlayer) {
            if (fakePlayer instanceof CreateDeployerOwnerAccessor deployer && deployer.dimparallel_factory$getDeployerOwner() != null) {
                return FactoryRuntime.require(level.getServer()).permits(true, level.dimension().location().toString(),
                    deployer.dimparallel_factory$getDeployerOwner(), permission, false);
            }
            return FactoryRuntime.require(level.getServer()).permitsFakePlayer(true,
                level.dimension().location().toString(), fakePlayer.getUUID(), permission);
        }
        boolean realPlayer = actor instanceof ServerPlayer && !(actor instanceof FakePlayer);
        UUID id = realPlayer ? actor.getUUID() : null;
        boolean bypass = realPlayer && ((ServerPlayer) actor).hasPermissions(2);
        return FactoryRuntime.require(level.getServer()).permits(true, level.dimension().location().toString(), id, permission, bypass);
    }

    private static void notifyDenied(Entity actor, String action) {
        if (actor instanceof ServerPlayer player && !(actor instanceof FakePlayer) && player.connection != null) {
            player.displayClientMessage(Component.literal("你没有在此工厂" + action + "的权限。"), true);
        }
    }
}
