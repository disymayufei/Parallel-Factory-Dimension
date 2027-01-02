package cn.disy920.dimparallel_factory.mixin;

import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.NaturalSpawner;
import org.spongepowered.asm.mixin.Mixin;

// These two classes acquire Carpet handlers at transformation time.
@Mixin(value = {ServerChunkCache.class, NaturalSpawner.class}, priority = 1900)
abstract class CarpetSpawnHooksMixin {}
