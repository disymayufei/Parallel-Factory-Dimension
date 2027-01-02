package cn.disy920.dimparallel_factory.factory.travel;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import cn.disy920.dimparallel_factory.factory.console.FactoryDisplayName;
import cn.disy920.dimparallel_factory.factory.permission.FactoryAdmission;
import cn.disy920.dimparallel_factory.mixin.PlayerListSaveAccessor;

import java.io.IOException;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNull;

/** 为玩家分配工厂，并处理进出工厂的传送。 */
public final class FactoryTravel {
    private static final String RETURN = "dimparallel_factory_return";
    private FactoryTravel() {}

    public static int enterOwn(ServerPlayer player) {
        try {
            String id = FactoryRuntime.require(player.getServer()).ensureOwned(player.getUUID());
            return enter(player, ResourceLocation.parse(id));
        } catch (IOException | IllegalArgumentException | IllegalStateException error) {
            return fail(player, "工厂分配失败：" + error.getMessage());
        }
    }

    public static int enter(ServerPlayer player, ResourceLocation dimension) {
        return enter(player, dimension, false);
    }

    static int enter(ServerPlayer player, ResourceLocation dimension, boolean creativeGear) {
        IndependentFactories.acquire(player.serverLevel());
        try {
            return enterChecked(player, dimension, creativeGear && player.isCreative() && player.hasPermissions(2));
        } catch (IllegalStateException | IllegalArgumentException error) {
            return fail(player, "无法进入工厂：" + error.getMessage());
        }
    }

    private static int enterChecked(ServerPlayer player, ResourceLocation dimension, boolean creativeGearBypass) {
        var server = player.getServer();
        var service = FactoryRuntime.require(server);
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, dimension);
        if (player.serverLevel().dimension().equals(key)) {
            return fail(player, "你已经在这个工厂维度。 ");
        }
        var owner = service.ownerOf(dimension.toString());
        if (owner.isEmpty()) {
            return fail(player, "这个维度不是已登记的工厂。 ");
        }
        if (!FactoryAdmission.mayUseGear(service, dimension.toString(), player.getUUID(), creativeGearBypass)) {
            return fail(player, "你没有使用时空齿轮进入这个维度的权限。 ");
        }
        var admission = FactoryAdmission.check(service, dimension.toString(), player.getUUID(), creativeGearBypass,
            () -> FactoryRuntime.loader(server).load(key).isPresent());
        if (admission == FactoryAdmission.Result.NOT_FACTORY) {
            return fail(player, "这个维度不是已登记的工厂。 ");
        }
        if (admission != FactoryAdmission.Result.ALLOWED) {
            return fail(player, FactoryAdmission.message(admission));
        }
        ServerLevel destination = server.getLevel(key);
        CompoundTag persisted = persisted(player);
        boolean currentlyInFactory = player.serverLevel().getChunkSource().getGenerator() instanceof FactoryChunkGenerator;
        if (currentlyInFactory && FactoryReturnLocation.read(persisted.getCompound(RETURN)).isEmpty()) {
            return fail(player, "未找到工厂外的返回位置，请先安全离开当前工厂。 ");
        }
        var visit = FactoryReturnLocation.lastVisit(persisted, dimension.toString());
        Vec3 spawn = null;
        float yaw = player.getYRot(), pitch = player.getXRot();
        if (visit.isPresent()) {
            var last = visit.get();
            spawn = FactoryExitLanding.exact(destination, player, new Vec3(last.x(), last.y(), last.z()));
            if (spawn != null) {
                yaw = last.yaw();
                pitch = last.pitch();
            }
        }
        if (spawn == null) {
            spawn = findSafeSpawn(destination, player);
        }
        if (spawn == null) {
            return fail(player, "工厂入口附近没有安全的落脚位置，请联系管理员。 ");
        }
        if (!currentlyInFactory) {
            persisted.put(RETURN, position(player).write());
            savePlayer(player);
        }
        var moved = player.changeDimension(new DimensionTransition(destination, spawn, Vec3.ZERO,
            yaw, pitch, DimensionTransition.PLACE_PORTAL_TICKET));
        if (moved == null || !player.serverLevel().dimension().equals(key)) {
            return fail(player, "传送被取消，未进入工厂。 ");
        }
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
        savePlayer(player);
        player.sendSystemMessage(Component.literal("已进入" + (PublicFactory.ID.equals(dimension.toString()) ? PublicFactory.NAME
            : FactoryDisplayName.playerName(server, owner.get()) + "的"
            + FactoryDisplayName.suffixOrDefault(service.suffix(dimension.toString()))) + "。"));
        return 1;
    }

    public static int leave(ServerPlayer player) {
        IndependentFactories.acquire(player.serverLevel());
        if (!(player.serverLevel().getChunkSource().getGenerator() instanceof FactoryChunkGenerator)) {
            return fail(player, "你不在工厂维度。 ");
        }
        CompoundTag persisted = persisted(player);
        var saved = FactoryReturnLocation.read(persisted.getCompound(RETURN));
        var landing = FactoryExitLanding.resolve(player, saved);
        if (landing.isEmpty()) {
            return fail(player, "主世界出生点附近没有能安全站立或容纳救援平台的空间，返回记录已保留。");
        }
        var target = landing.get();
        var moved = player.changeDimension(new DimensionTransition(target.level(), target.pos(), Vec3.ZERO,
            target.yaw(), target.pitch(), DimensionTransition.PLACE_PORTAL_TICKET));
        if (moved == null || player.serverLevel() != target.level()) {
            return fail(player, "传送被取消，仍在工厂。 ");
        }
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
        persisted.remove(RETURN);
        savePlayer(player);
        player.sendSystemMessage(Component.literal(target.message()));
        return 1;
    }

    /** 末地出口使用主世界救援落点时，不读取或消费齿轮的往返记录。 */
    public static DimensionTransition endExitFallback(ServerPlayer player, boolean missingSpawn,
            DimensionTransition.PostDimensionTransition after) {
        var target = FactoryExitLanding.resolve(player, Optional.empty());
        if (target.isPresent()) {
            var landing = target.get();
            return new DimensionTransition(landing.level(), landing.pos(), Vec3.ZERO, landing.yaw(), landing.pitch(), missingSpawn, after);
        }
        var world = player.serverLevel().getServer().overworld();
        return missingSpawn ? DimensionTransition.missingRespawnBlock(world, player, after) : new DimensionTransition(world, player, after);
    }

    /** 原版选择登录维度前，为离线期间被移出工厂的玩家恢复返回位置。 */
    public static @NotNull Optional<ResourceKey<Level>> restoreRevokedLogin(ServerPlayer player) {
        CompoundTag persisted = persisted(player);
        var saved = FactoryReturnLocation.read(persisted.getCompound(RETURN));
        var landing = FactoryExitLanding.resolve(player, saved);
        if (landing.isEmpty()) {
            return Optional.empty();
        }
        var target = landing.get();
        var pos = target.pos();
        player.absMoveTo(pos.x, pos.y, pos.z, target.yaw(), target.pitch());
        player.resetFallDistance();
        player.setDeltaMovement(Vec3.ZERO);
        persisted.remove(RETURN);
        return Optional.of(target.level().dimension());
    }

    private static boolean isSafeSpawn(ServerLevel destination, ServerPlayer player, Vec3 pos) {
        BlockPos feet = BlockPos.containing(pos);
        var box = player.getBoundingBox().move(pos.subtract(player.position()));
        if (!destination.isInWorldBounds(feet) || box.minY < destination.getMinBuildHeight()
                || box.maxY > destination.getMaxBuildHeight() || !destination.getWorldBorder().isWithinBounds(box)) {
            return false;
        }
        destination.getChunk(feet);
        BlockPos head = BlockPos.containing(pos.x, Math.nextDown(box.maxY), pos.z);
        BlockPos support = BlockPos.containing(pos.x, pos.y - 0.02, pos.z);
        BlockState supportState = destination.getBlockState(support);
        if (!player.getAbilities().flying && !supportState.isFaceSturdy(destination, support, Direction.UP)) {
            return false;
        }
        return destination.noCollision(player, box)
            && destination.getFluidState(feet).isEmpty() && destination.getFluidState(head).isEmpty()
            && !hazardous(destination.getBlockState(feet)) && !hazardous(destination.getBlockState(head))
            && !hazardous(supportState);
    }

    static boolean hazardous(BlockState state) {
        if (state.is(BlockTags.FIRE) || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS)
                || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.POWDER_SNOW)
                || state.is(Blocks.WITHER_ROSE) || state.is(Blocks.POINTED_DRIPSTONE) || state.is(Blocks.LAVA_CAULDRON)
                || state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_GATEWAY)) {
            return true;
        }
        return (state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE))
            && state.getValue(BlockStateProperties.LIT);
    }

    private static @Nullable Vec3 findSafeSpawn(ServerLevel level, ServerPlayer player) {
        for (int radius = 0; radius <= 32; radius += 8) {
            for (int x = -radius; x <= radius; x += 8) {
                for (int z = -radius; z <= radius; z += 8) {
                    if (radius != 0 && Math.abs(x) != radius && Math.abs(z) != radius) {
                        continue;
                    }
                    level.getChunk(x >> 4, z >> 4);
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                    if (y <= level.getMinBuildHeight() || y + 1 >= level.getMaxBuildHeight()) {
                        continue;
                    }
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!level.getWorldBorder().isWithinBounds(pos)
                            || !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
                            || !level.getBlockState(pos).isAir() || !level.getBlockState(pos.above()).isAir()) {
                        continue;
                    }
                    Vec3 destination = Vec3.atBottomCenterOf(pos);
                    if (isSafeSpawn(level, player, destination)) {
                        return destination;
                    }
                }
            }
        }
        return null;
    }

    // NeoForge 在玩家移出来源维度后、应用目标坐标前触发此事件。
    public static void rememberDeparture(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && player.getRemovalReason() == Entity.RemovalReason.CHANGED_DIMENSION
                && event.getLevel() == player.serverLevel() && player.serverLevel().getChunkSource().getGenerator() instanceof FactoryChunkGenerator
                && cn.disy920.dimparallel_factory.core.DimensionTickCoordinator.serverFeaturesEnabled()) {
            position(player).rememberVisit(persisted(player));
        }
    }

    private static FactoryReturnLocation position(ServerPlayer player) {
        return new FactoryReturnLocation(player.serverLevel().dimension().location().toString(), player.getX(), player.getY(),
            player.getZ(), player.getYRot(), player.getXRot());
    }

    public static @NotNull CompoundTag persisted(ServerPlayer player) {
        CompoundTag root = player.getPersistentData();
        if (!root.contains(Player.PERSISTED_NBT_TAG, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            root.put(Player.PERSISTED_NBT_TAG, new CompoundTag());
        }
        return root.getCompound(Player.PERSISTED_NBT_TAG);
    }

    static void savePlayer(ServerPlayer player) {
        ((PlayerListSaveAccessor) player.getServer().getPlayerList()).dimparallel_factory$savePlayer(player);
    }

    private static int fail(ServerPlayer player, String message) {
        player.sendSystemMessage(Component.literal(message));
        return 0;
    }
}
