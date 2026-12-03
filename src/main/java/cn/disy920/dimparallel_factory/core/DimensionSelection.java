package cn.disy920.dimparallel_factory.core;

import java.util.List;
import java.util.Objects;

/** 根据服务器当前的维度快照选择，不沿用启动时的列表。 */
public final class DimensionSelection {
    private DimensionSelection() {}

    public static <T> List<T> secondary(List<T> levels, T overworld) {
        return levels.stream().filter(level -> !Objects.equals(level, overworld)).toList();
    }
}
