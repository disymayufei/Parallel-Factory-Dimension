package cn.disy920.dimparallel_factory.core;

import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

/** 只在绑定时检查一次。自定义坐标访问器可能返回随结构移动的位置。 */
public final class TickerPositions {
    private TickerPositions() {}

    private static final ClassValue<Boolean> FIXED = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("getBlockPos").getDeclaringClass() == BlockEntity.class;
            } catch (NoSuchMethodException | SecurityException | LinkageError ignored) {
                // 某些附属的公开方法签名会引用未安装的可选依赖。无法判定时仍走原路径。
                return false;
            }
        }
    };

    public static @Nullable BlockPos forBinding(BlockEntity entity) {
        if (!DimParallelConfig.cacheBlockEntityTickerPositions || !DimensionTickCoordinator.serverFeaturesEnabled()
                || !(entity.getLevel() instanceof ServerLevel) || !FIXED.get(entity.getClass())) {
            return null;
        }
        BlockPos position = entity.getBlockPos();
        return position != null && position.getClass() == BlockPos.class ? position : null;
    }
}
