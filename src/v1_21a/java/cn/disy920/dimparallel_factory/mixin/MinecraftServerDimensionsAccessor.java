package cn.disy920.dimparallel_factory.mixin;

import java.util.Map;
import java.util.concurrent.Executor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MinecraftServer.class)
public interface MinecraftServerDimensionsAccessor {
    @Accessor("levels")
    Map<ResourceKey<Level>, ServerLevel> dimparallel_factory$levels();

    @Accessor("executor")
    Executor dimparallel_factory$executor();

    @Accessor("storageSource")
    LevelStorageSource.LevelStorageAccess dimparallel_factory$storage();
}
