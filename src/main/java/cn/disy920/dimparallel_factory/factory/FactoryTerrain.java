package cn.disy920.dimparallel_factory.factory;

/** 工厂区域以维度原点为中心，大小固定，边缘与区块对齐。 */
public final class FactoryTerrain {
    public static final int MIN_BLOCK = -128;
    public static final int MAX_BLOCK_EXCLUSIVE = 128;
    private FactoryTerrain() {}

    public static boolean containsBlock(int x, int z) {
        return x >= MIN_BLOCK && x < MAX_BLOCK_EXCLUSIVE && z >= MIN_BLOCK && z < MAX_BLOCK_EXCLUSIVE;
    }

    public static boolean containsChunk(int x, int z) {
        return x >= -8 && x < 8 && z >= -8 && z < 8;
    }
}
