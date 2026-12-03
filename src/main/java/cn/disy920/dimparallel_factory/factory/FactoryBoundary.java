package cn.disy920.dimparallel_factory.factory;

/** 工厂实际占地区域的固定边界，与作用于整个维度的玩家操作权限分别判断。 */
public final class FactoryBoundary {
    private FactoryBoundary() {}

    public static boolean crosses(int x1, int z1, int x2, int z2) {
        return FactoryTerrain.containsBlock(x1, z1) != FactoryTerrain.containsBlock(x2, z2);
    }

    public static boolean incoming(int x1, int z1, int x2, int z2) {
        return !FactoryTerrain.containsBlock(x1, z1) && FactoryTerrain.containsBlock(x2, z2);
    }
}
