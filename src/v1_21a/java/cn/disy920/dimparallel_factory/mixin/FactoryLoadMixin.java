package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.BlockEntityProfile;
import cn.disy920.dimparallel_factory.factory.performance.DimensionTimings.Kind;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.entity.EntityTickList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerLevel.class)
abstract class FactoryLoadMixin {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/entity/EntityTickList;forEach(Ljava/util/function/Consumer;)V"))
    private void dimparallel_factory$entities(EntityTickList list, Consumer<Entity> action, Operation<Void> original) {
        var profile = BlockEntityProfile.current((ServerLevel)(Object)this);
        if (profile == null) {
            original.call(list,action);
            return;
        }
        Consumer<Entity> measured = entity -> profile.measureEntity(entity,action);
        original.call(list,measured);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerChunkCache;tick(Ljava/util/function/BooleanSupplier;Z)V"))
    private void dimparallel_factory$chunkSource(ServerChunkCache cache, BooleanSupplier time, boolean tickChunks,
                                                Operation<Void> original) {
        var timings = BlockEntityProfile.currentTimings();
        if (timings == null) {
            original.call(cache,time,tickChunks);
            return;
        }
        timings.enter(Kind.CHUNK);
        try {
            original.call(cache,time,tickChunks);
        } finally {
            timings.exit();
        }
    }

    @WrapMethod(method = "tickChunk")
    private void dimparallel_factory$chunk(LevelChunk chunk, int speed, Operation<Void> original) {
        var profile = BlockEntityProfile.current((ServerLevel)(Object)this);
        if (profile == null) {
            original.call(chunk,speed);
            return;
        }
        profile.measureChunk(chunk.getPos(),() -> original.call(chunk,speed));
    }
}
