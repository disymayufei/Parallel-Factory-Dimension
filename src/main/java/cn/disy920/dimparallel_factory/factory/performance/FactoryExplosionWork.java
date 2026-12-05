package cn.disy920.dimparallel_factory.factory.performance;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** 预算属于一次爆炸，嵌套爆炸和各维度的工作线程互不占用对方的预算。 */
public final class FactoryExplosionWork {
    public static final float MAX_RADIUS = 32;
    private static final int MAX_BLOCK_STEPS = 65_536;
    private static final int MAX_RAYS = 2_048;
    private static final int MAX_CELLS = 65_536;
    private static final int MAX_SAMPLES = 128;
    private static final int MAX_RAY_LENGTH = 96;
    private static final ThreadLocal<FactoryExplosionWork> CURRENT = new ThreadLocal<>();
    private final Level level;
    private int blockSteps = MAX_BLOCK_STEPS;
    private int rays = MAX_RAYS;
    private int cells = MAX_CELLS;
    private boolean clipping;
    private Entity lastEntity;
    private AABB lastBox;
    private Vec3 lastCenter;
    private float lastExposure;

    public FactoryExplosionWork(Level level) {
        this.level = level;
    }

    public static boolean applies(Level level) {
        return level instanceof ServerLevel server && DimensionTickCoordinator.serverFeaturesEnabled()
            && server.getChunkSource().getGenerator() instanceof FactoryChunkGenerator;
    }

    public static float radius(float input) {
        return Float.isFinite(input) ? Mth.clamp(input, 0, MAX_RADIUS) : 0;
    }

    public static FactoryExplosionWork current() {
        return CURRENT.get();
    }

    public static void use(FactoryExplosionWork work) {
        if (work == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(work);
        }
    }

    public boolean hasBlockSteps() {
        return blockSteps > 0;
    }

    public boolean step(BlockPos pos, double x, double y, double z) {
        if (blockSteps <= 0) {
            return false;
        }
        blockSteps--;
        return blockSteps > 0 && pos.distToCenterSqr(x, y, z) <= 64 * 64;
    }

    public static boolean validPoint(double x, double y, double z) {
        return Math.abs(x) <= 30_000_000 && Math.abs(y) <= 30_000_000 && Math.abs(z) <= 30_000_000;
    }

    private static boolean validRay(Vec3 a, Vec3 b) {
        return validPoint(a.x, a.y, a.z) && validPoint(b.x, b.y, b.z)
            && a.distanceToSqr(b) <= MAX_RAY_LENGTH * MAX_RAY_LENGTH;
    }

    /** 同时检查 clip 实现变换后的实际 DDA 端点；预扣整条射线可能访问的方格数。 */
    public static void checkTraversal(Vec3 from, Vec3 to) {
        var work = CURRENT.get();
        if (work == null || !work.clipping) {
            return;
        }
        if (!validRay(from, to)) {
            throw BlockedRay.INSTANCE;
        }
        int bound = 4 + Mth.ceil(Math.abs(from.x - to.x)) + Mth.ceil(Math.abs(from.y - to.y))
            + Mth.ceil(Math.abs(from.z - to.z));
        if (bound > work.cells) {
            work.cells = 0;
            throw BlockedRay.INSTANCE;
        }
        work.cells -= bound;
    }

    private static final class BlockedRay extends RuntimeException {
        static final BlockedRay INSTANCE = new BlockedRay();
        private BlockedRay() { super(null, null, false, false); }
    }

    public static float exposure(Vec3 center, Entity entity) {
        var previous = current();
        if (previous != null && previous.level == entity.level()) {
            return previous.measure(center, entity);
        }
        var work = new FactoryExplosionWork(entity.level());
        use(work);
        try {
            return work.measure(center, entity);
        } finally {
            use(previous);
        }
    }

    private float measure(Vec3 center, Entity entity) {
        var box = entity.getBoundingBox();
        if (entity == lastEntity && center.equals(lastCenter) && box.equals(lastBox)) {
            return lastExposure;
        }
        float exposure = sample(center, entity, box);
        lastEntity = entity;
        lastCenter = center;
        lastBox = box;
        lastExposure = exposure;
        return exposure;
    }

    private float sample(Vec3 center, Entity entity, AABB box) {
        if (rays == 0 || cells == 0 || !validPoint(center.x, center.y, center.z)
            || !validPoint(box.minX, box.minY, box.minZ) || !validPoint(box.maxX, box.maxY, box.maxZ)
            || box.distanceToSqr(center) > MAX_RAY_LENGTH * MAX_RAY_LENGTH) {
            return 0;
        }
        double dx = 1 / (box.getXsize() * 2 + 1);
        double dy = 1 / (box.getYsize() * 2 + 1);
        double dz = 1 / (box.getZsize() * 2 + 1);
        // 普通实体沿用原版的步长和 X/Z 偏移。过大的包围盒均匀取 3×3×3 个点。
        boolean coarse = (Math.floor(1 / dx) + 1) * (Math.floor(1 / dy) + 1) * (Math.floor(1 / dz) + 1) > MAX_SAMPLES;
        double offsetX = coarse ? 0 : (1 - Math.floor(1 / dx) * dx) / 2;
        double offsetZ = coarse ? 0 : (1 - Math.floor(1 / dz) * dz) / 2;
        if (coarse) {
            dx = dy = dz = 0.5;
        }
        int visible = 0;
        int total = 0;
        boolean wasClipping = clipping;
        clipping = true;
        try {
            for (double x = 0; x <= 1; x += dx) {
                for (double y = 0; y <= 1; y += dy) {
                    for (double z = 0; z <= 1; z += dz) {
                        total++;
                        if (total > MAX_SAMPLES || rays == 0 || cells == 0) {
                            return 0;
                        }
                        rays--;
                        var from = new Vec3(Mth.lerp(x, box.minX, box.maxX) + offsetX,
                            Mth.lerp(y, box.minY, box.maxY), Mth.lerp(z, box.minZ, box.maxZ) + offsetZ);
                        if (validRay(from, center) && level.clip(new ClipContext(from, center, ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE, entity)).getType() == HitResult.Type.MISS) {
                            visible++;
                        }
                    }
                }
            }
        } catch (BlockedRay blocked) {
            return 0;
        } finally {
            clipping = wasClipping;
        }
        return (float)visible / total;
    }
}
