package cn.disy920.dimparallel_factory.factory.vein;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.FactoryChunkGenerator;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;

import com.mojang.datafixers.util.Pair;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public final class FactoryVeinAccess {
    private FactoryVeinAccess() {}
    public interface ChunkData {
        void dimparallel_factory$assignVein(ServerLevel level,int cell,FactoryVein kind);
    }
    public static void noteExtraction(ServerLevel level,int cell,FactoryVein kind) {
        FactoryRuntime.require(level.getServer()).recordMineTime(level.dimension().location().toString(),cell,kind,System.currentTimeMillis());
    }

    public static void checkLegacy(ServerLevel level,int cell,FactoryVein kind,long extracted) {
        var service=FactoryRuntime.require(level.getServer());
        String id=level.dimension().location().toString();
        if (service.firstMined(id,cell)<0) {
            service.recordMineTime(id,cell,kind,extracted>0 ? System.currentTimeMillis() : 0);
        }
    }

    public static boolean managed(ServerLevel level) {
        return level.getChunkSource().getGenerator() instanceof FactoryChunkGenerator
            && DimensionTickCoordinator.serverFeaturesEnabled();
    }

    public static @NotNull Map<Integer,FactoryVein> sites(ServerLevel level) {
        return FactoryRuntime.require(level.getServer()).veins(level.dimension().location().toString());
    }

    public static @Nullable Pair<BlockPos,RecipeHolder<?>> nearest(ServerLevel level, BlockPos origin, int radius,
            Predicate<RecipeHolder<?>> filter) {
        Pair<BlockPos,RecipeHolder<?>> result = null;
        double best = Double.POSITIVE_INFINITY;
        for (var entry : sites(level).entrySet()) {
            int cx=FactoryVein.x(entry.getKey()), cz=FactoryVein.z(entry.getKey());
            var recipe=level.getRecipeManager().byKey(entry.getValue().recipe);
            if (radius < 0 || recipe.isEmpty() || !filter.test(recipe.get())) {
                continue;
            }
            var pos=new BlockPos(cx*16+8,0,cz*16+8);
            double dx=(double)pos.getX()-origin.getX(), dz=(double)pos.getZ()-origin.getZ();
            double distance=dx*dx+dz*dz;
            if (distance<best || distance==best && pos.compareTo(result.getFirst())<0) {
                best=distance;
                result=Pair.of(pos,recipe.get());
            }
        }
        return result;
    }
}
