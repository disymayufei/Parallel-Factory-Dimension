package cn.disy920.dimparallel_factory.factory;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.concurrent.CompletableFuture;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import org.jetbrains.annotations.NotNull;

/** 平坦地形生成器。工厂地面大小为 256×256 格，边缘与区块对齐。 */
public final class FactoryChunkGenerator extends FlatLevelSource {
    public static final MapCodec<FactoryChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(instance ->
        instance.group(FlatLevelGeneratorSettings.CODEC.fieldOf("settings").forGetter(FactoryChunkGenerator::settings))
            .apply(instance, instance.stable(FactoryChunkGenerator::new)));

    public FactoryChunkGenerator(FlatLevelGeneratorSettings settings) { super(settings); }

    @Override
    protected @NotNull MapCodec<? extends ChunkGenerator> codec() { return CODEC; }

    @Override
    public @NotNull CompletableFuture<ChunkAccess> fillFromNoise(
            @NotNull Blender blender,
            @NotNull RandomState random,
            @NotNull StructureManager structures, ChunkAccess chunk
    ) {
        if (!FactoryTerrain.containsChunk(chunk.getPos().x, chunk.getPos().z)) {
            return CompletableFuture.completedFuture(chunk);
        }
        return super.fillFromNoise(blender, random, structures, chunk);
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.@NotNull Types type, @NotNull LevelHeightAccessor height, @NotNull RandomState random) {
        return FactoryTerrain.containsBlock(x, z) ? super.getBaseHeight(x, z, type, height, random) : height.getMinBuildHeight();
    }

    @Override
    public @NotNull NoiseColumn getBaseColumn(int x, int z, @NotNull LevelHeightAccessor height, @NotNull RandomState random) {
        return FactoryTerrain.containsBlock(x, z) ? super.getBaseColumn(x, z, height, random)
            : new NoiseColumn(height.getMinBuildHeight(), new net.minecraft.world.level.block.state.BlockState[0]);
    }
}
