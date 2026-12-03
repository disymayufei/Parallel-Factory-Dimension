package cn.disy920.dimparallel_factory.factory.travel;

import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;

import java.util.ArrayList;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNull;

/** 读取世界和搭建应急落脚平台都在服务器主线程执行。 */
record FactoryExitLanding(ServerLevel level, Vec3 pos, float yaw, float pitch, String message) {
    private static final int DROP = 64;
    private static final int RETURN_RADIUS = 8;
    private static final int SPAWN_RADIUS = 12;

    static @NotNull Optional<FactoryExitLanding> resolve(ServerPlayer player, @NotNull Optional<FactoryReturnLocation> saved) {
        var server = player.serverLevel().getServer();
        if (saved.isPresent()) {
            var s = saved.get();
            var key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(s.dimension()));
            var level = server.getLevel(key);
            if (level != null && !(level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator)
                    && Math.abs(s.x()) < 30_000_000 && Math.abs(s.z()) < 30_000_000) {
                Vec3 original = new Vec3(s.x(), s.y(), s.z());
                var exact = exact(level, player, original);
                if (exact != null) {
                    return Optional.of(new FactoryExitLanding(level, exact, s.yaw(), s.pitch(), "已返回进入工厂前的位置。"));
                }
                var near = nearby(level, player, BlockPos.containing(original), RETURN_RADIUS, false);
                if (near != null) {
                    return Optional.of(new FactoryExitLanding(level, near, s.yaw(), s.pitch(), "已返回原位置附近的安全落脚点。"));
                }
            }
        }
        var world = server.overworld();
        var spawn = world.getSharedSpawnPos();
        var safe = nearby(world, player, spawn, SPAWN_RADIUS, true);
        if (safe != null) {
            return Optional.of(new FactoryExitLanding(world, safe, world.getSharedSpawnAngle(), 0, "已安全返回主世界出生点附近。"));
        }
        var platform = platform(world, player, spawn);
        if (platform == null) {
            return Optional.empty();
        }
        return Optional.of(new FactoryExitLanding(world, platform, world.getSharedSpawnAngle(), 0,
            "主世界出生点附近没有安全地面，已生成黑曜石平台并送你返回。"));
    }

    private static AABB standingBox(ServerPlayer player, Vec3 pos) {
        return player.getDimensions(Pose.STANDING).makeBoundingBox(pos);
    }

    private static boolean inside(ServerLevel level, AABB box) {
        return box.minY >= level.getMinBuildHeight() && box.maxY <= level.getMaxBuildHeight()
            && level.getWorldBorder().isWithinBounds(box);
    }

    private static boolean clear(ServerLevel level, AABB box) {
        return BlockPos.betweenClosedStream(box).noneMatch(p -> {
            var state = level.getBlockState(p);
            return !state.getFluidState().isEmpty() || FactoryTravel.hazardous(state);
        });
    }

    static @Nullable Vec3 exact(ServerLevel level, ServerPlayer player, Vec3 pos) {
        AABB box = standingBox(player, pos);
        if (!inside(level, box)) {
            return null;
        }
        // 查询跨区块边缘的碰撞形状前，先读取实体身体所覆盖的所有方块列。
        if (!clear(level, box.deflate(1e-6)) || !level.noCollision(player, box)) {
            return null;
        }
        double drop = 0;
        if (!player.getAbilities().flying) {
            double probe = -(DROP + 0.001);
            drop = Shapes.collide(Direction.Axis.Y, box, level.getBlockCollisions(player, box.expandTowards(0, probe, 0)), probe);
            if (drop < -DROP) {
                return null;
            }
        }
        var landed = box.move(0, drop, 0);
        var swept = box.expandTowards(0, drop, 0).deflate(1e-6);
        if (!inside(level, landed) || !level.noCollision(player, landed) || !clear(level, swept)
                || !clear(level, new AABB(swept.minX, landed.minY - 0.001, swept.minZ, swept.maxX, landed.minY, swept.maxZ))) {
            return null;
        }
        return pos.add(0, drop, 0);
    }

    private static @Nullable Vec3 nearby(ServerLevel level, ServerPlayer player, BlockPos origin, int radius, boolean includeSurface) {
        int base = Mth.clamp(origin.getY(), level.getMinBuildHeight() + 1, level.getMaxBuildHeight() - 1);
        for (var column : BlockPos.spiralAround(origin.atY(base), radius, Direction.EAST, Direction.SOUTH)) {
            int x = column.getX(), z = column.getZ();
            if (!level.isInWorldBounds(column) || !level.getWorldBorder().isWithinBounds(x + 0.5, z + 0.5)) {
                continue;
            }
            int surfaceFloor = level.getChunkAt(column).getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            int lowest = Math.max(base - DROP - 1, level.getMinBuildHeight());
            int highest = Math.min(base + 7, surfaceFloor);
            int start = Math.min(base - 1, highest);
            for (int delta = 0; start - delta >= lowest || start + delta + 1 <= highest; delta++) {
                int lower = start - delta;
                if (lower >= lowest) {
                    Vec3 pos = onFloor(level, player, new BlockPos(x, lower, z));
                    if (pos != null) {
                        return pos;
                    }
                }
                int upper = start + delta + 1;
                if (upper <= highest) {
                    Vec3 pos = onFloor(level, player, new BlockPos(x, upper, z));
                    if (pos != null) {
                        return pos;
                    }
                }
            }
            if (includeSurface && surfaceFloor >= level.getMinBuildHeight() && (surfaceFloor < lowest || surfaceFloor > highest)) {
                Vec3 pos = onFloor(level, player, new BlockPos(x, surfaceFloor, z));
                if (pos != null) {
                    return pos;
                }
            }
        }
        return null;
    }

    private static @Nullable Vec3 onFloor(ServerLevel level, ServerPlayer player, BlockPos floor) {
        var state = level.getBlockState(floor);
        if (state.isAir() || !state.getFluidState().isEmpty() || FactoryTravel.hazardous(state)) {
            return null;
        }
        if (level.getBlockState(floor.above()).isCollisionShapeFullBlock(level, floor.above())) {
            return null;
        }
        double height = state.getCollisionShape(level, floor).max(Direction.Axis.Y, 0.5, 0.5);
        if (!(height > 0)) {
            return null;
        }
        Vec3 pos = Vec3.atBottomCenterOf(floor).add(0, height, 0);
        var box = standingBox(player, pos);
        return inside(level, box) && clear(level, box.deflate(1e-6)) && level.noCollision(player, box) ? pos : null;
    }

    private static @Nullable Vec3 platform(ServerLevel level, ServerPlayer player, BlockPos spawn) {
        int headroom = Mth.ceil(player.getDimensions(Pose.STANDING).height());
        int highest = level.getMaxBuildHeight() - headroom - 1;
        if (highest < level.getMinBuildHeight()) {
            return null;
        }
        int base = Mth.clamp(Math.max(spawn.getY() - 1, level.getSeaLevel()), level.getMinBuildHeight(), highest);
        for (var column : BlockPos.spiralAround(spawn.atY(base), SPAWN_RADIUS, Direction.EAST, Direction.SOUTH)) {
            if (!level.isInWorldBounds(column) || !level.getWorldBorder().isWithinBounds(
                    new AABB(column.getX()-1, base, column.getZ()-1, column.getX()+2, base+1, column.getZ()+2))) {
                continue;
            }
            int surface = level.getChunkAt(column).getHeight(Heightmap.Types.WORLD_SURFACE, column.getX(), column.getZ()) + 1;
            int start = Mth.clamp(Math.max(base, surface), base, highest);
            // 先向上寻找落脚点；若顶部受阻，再检查顶盖下方的空间。
            for (int y = start; y <= highest; y++) {
                var pos = tryPlatform(level, player, column.atY(y), headroom);
                if (pos != null) {
                    return pos;
                }
            }
            for (int y = start - 1; y >= level.getMinBuildHeight(); y--) {
                var pos = tryPlatform(level, player, column.atY(y), headroom);
                if (pos != null) {
                    return pos;
                }
            }
        }
        return null;
    }

    private static @Nullable Vec3 tryPlatform(ServerLevel level, ServerPlayer player, BlockPos center, int headroom) {
        if (!level.getBlockState(center).isAir()) {
            return null;
        }
        for (var p : BlockPos.betweenClosed(center.offset(-1, 0, -1), center.offset(1, headroom, 1))) {
            if (!level.getBlockState(p).isAir() || level.getBlockEntity(p) != null) {
                return null;
            }
        }
        Vec3 pos = Vec3.atBottomCenterOf(center.above());
        AABB body = standingBox(player, pos);
        if (!inside(level, body) || !level.noCollision(player, body)) {
            return null;
        }
        var placed = new ArrayList<BlockPos>(9);
        for (var p : BlockPos.betweenClosed(center.offset(-1, 0, -1), center.offset(1, 0, 1))) {
            if (!level.isEmptyBlock(p) || !level.setBlock(p, Blocks.OBSIDIAN.defaultBlockState(), Block.UPDATE_ALL)) {
                break;
            }
            placed.add(p.immutable());
        }
        if (placed.size() == 9 && placed.stream().allMatch(p -> level.getBlockState(p).is(Blocks.OBSIDIAN))
                && clear(level, body.deflate(1e-6)) && level.noCollision(player, body)) {
            return pos;
        }
        for (var p : placed) {
            if (level.getBlockState(p).is(Blocks.OBSIDIAN)) {
                level.removeBlock(p, false);
            }
        }
        return null;
    }
}
