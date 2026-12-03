package cn.disy920.dimparallel_factory.item;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.animal.Turtle;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.NotNull;

public final class BiomassCapsule extends Item {
    private static final String TOKEN = "dimparallel_capsule_id";
    private static final String MESSAGE = "item.dimparallel_factory.biomass_capsule.";
    private static final Set<EntityType<?>> SUPPORTED = Set.of(EntityType.COW, EntityType.MOOSHROOM, EntityType.SHEEP,
        EntityType.PIG, EntityType.CHICKEN, EntityType.RABBIT, EntityType.BEE, EntityType.FROG, EntityType.ARMADILLO,
        EntityType.GOAT, EntityType.SNIFFER, EntityType.TURTLE, EntityType.CAT, EntityType.WOLF, EntityType.PARROT,
        EntityType.HORSE, EntityType.DONKEY, EntityType.MULE, EntityType.VILLAGER);
    private static final List<MemoryModuleType<GlobalPos>> VILLAGER_SITES = List.of(MemoryModuleType.HOME,
        MemoryModuleType.JOB_SITE, MemoryModuleType.POTENTIAL_JOB_SITE, MemoryModuleType.MEETING_POINT);

    public BiomassCapsule() {
        super(new Properties().stacksTo(1));
    }

    public static boolean isFilled(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).contains(TOKEN);
    }

    public static boolean captures(ItemStack stack, Entity target) {
        return stack.getItem() instanceof BiomassCapsule && !isFilled(stack) && SUPPORTED.contains(target.getType());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void interact(PlayerInteractEvent.EntityInteract event) {
        ItemStack stack = event.getItemStack();
        if (!captures(stack, event.getTarget()) || !(event.getTarget() instanceof Mob mob) || event.getEntity().isSpectator()) {
            return;
        }
        InteractionResult result = event.getEntity() instanceof ServerPlayer player
            ? capture(player, stack, mob) : InteractionResult.SUCCESS;
        event.setCancellationResult(result);
        event.setCanceled(true);
    }

    private static InteractionResult capture(ServerPlayer player, ItemStack stack, Mob mob) {
        if (!DimensionTickCoordinator.serverFeaturesEnabled()) {
            return fail(player, "disabled");
        }
        if (!FactoryProtection.canPlayerPerform(player, "use_entity")) {
            return InteractionResult.FAIL;
        }
        if (!mob.isAlive() || mob.isPassenger() || mob.isVehicle() || mob.isLeashed()
                || mob instanceof Villager villager && villager.isTrading()) {
            return fail(player, "busy");
        }
        ItemLore lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
        if (lore.lines().size() >= 256) {
            return fail(player, "lore_full");
        }
        if (mob.isSleeping()) {
            mob.stopSleeping();
        }
        CompoundTag data = new CompoundTag();
        if (!mob.save(data)) {
            return fail(player, "busy");
        }
        Component species = mob.getType().getDescription();
        Component line = mob.hasCustomName()
            ? Component.translatable(MESSAGE + "contains_named", species, mob.getCustomName())
            : Component.translatable(MESSAGE + "contains", species);
        if (mob instanceof Villager villager) {
            VILLAGER_SITES.forEach(villager::releasePoi);
        }
        UUID token = CapsuleStorage.get(player.serverLevel()).store(data);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putUUID(TOKEN, token));
        stack.set(DataComponents.LORE, lore.withLineAdded(line));
        mob.discard();
        return InteractionResult.CONSUME;
    }

    @Override
    public @NotNull InteractionResult onItemUseFirst(@NotNull ItemStack stack, @NotNull UseOnContext context) {
        if (!isFilled(stack)) {
            return InteractionResult.PASS;
        }
        if (context.getLevel().isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (!(context.getPlayer() instanceof ServerPlayer player) || player.isSpectator()) {
            return InteractionResult.FAIL;
        }
        if (!DimensionTickCoordinator.serverFeaturesEnabled()) {
            return fail(player, "disabled");
        }
        ServerLevel level = player.serverLevel();
        if (!(level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)) {
            return fail(player, "factory_only");
        }
        if (!FactoryProtection.canPlayerPerform(player, "use_entity")) {
            return InteractionResult.FAIL;
        }
        CompoundTag custom = stack.get(DataComponents.CUSTOM_DATA).copyTag();
        if (!custom.hasUUID(TOKEN)) {
            return fail(player, "missing");
        }
        UUID token = custom.getUUID(TOKEN);
        CapsuleStorage storage = CapsuleStorage.get(level);
        CompoundTag data = storage.get(token);
        EntityType<?> type = EntityType.by(data).orElse(null);
        if (type == null || !SUPPORTED.contains(type) || !data.hasUUID("UUID")) {
            return fail(player, "missing");
        }
        UUID originalId = data.getUUID("UUID");
        for (ServerLevel other : level.getServer().getAllLevels()) {
            if (other.getEntity(originalId) != null) {
                return fail(player, "duplicate");
            }
        }
        if (!(type.create(level) instanceof Mob mob)) {
            return fail(player, "missing");
        }
        if (mob instanceof Bee) {
            data.remove(Bee.TAG_FLOWER_POS);
            data.remove(Bee.TAG_HIVE_POS);
        }
        mob.load(data);
        BlockPos pos = context.getClickedPos().relative(context.getClickedFace());
        mob.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, mob.getYRot(), 0);
        mob.setDeltaMovement(Vec3.ZERO);
        mob.fallDistance = 0;
        var box = mob.getBoundingBox();
        var border = level.getWorldBorder();
        if (box.minY < level.getMinBuildHeight() || box.maxY > level.getMaxBuildHeight()
                || box.minX < border.getMinX() || box.maxX > border.getMaxX()
                || box.minZ < border.getMinZ() || box.maxZ > border.getMaxZ()
                || !level.noCollision(mob, box)) {
            return fail(player, "blocked");
        }
        if (mob instanceof Villager villager) {
            VILLAGER_SITES.forEach(villager.getBrain()::eraseMemory);
        }
        if (mob instanceof Turtle turtle) {
            turtle.setHomePos(pos);
        }
        if (!level.addFreshEntity(mob)) {
            return fail(player, "blocked");
        }
        storage.redeem(token);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.remove(TOKEN));
        clearContentsLine(stack);
        return InteractionResult.CONSUME;
    }

    private static void clearContentsLine(ItemStack stack) {
        var lines = new ArrayList<>(stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
        for (int i = lines.size() - 1; i >= 0; i--) {
            if (lines.get(i).getContents() instanceof TranslatableContents text
                    && (text.getKey().equals(MESSAGE + "contains") || text.getKey().equals(MESSAGE + "contains_named"))) {
                lines.remove(i);
                break;
            }
        }
        if (lines.isEmpty()) {
            stack.remove(DataComponents.LORE);
        } else {
            stack.set(DataComponents.LORE, new ItemLore(lines));
        }
    }

    private static InteractionResult fail(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable(MESSAGE + key), true);
        return InteractionResult.FAIL;
    }
}
