package cn.disy920.dimparallel_factory.mixin;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = {
    "com.simibubi.create.content.kinetics.belt.BeltShapes",
    "com.simibubi.create.content.logistics.chute.ChuteShapes"
}, remap = false)
abstract class CreateShapeCachesMixin {
    @Shadow(remap = false) static Map<BlockState, VoxelShape> cache;
    @Shadow(remap = false) static Map<BlockState, VoxelShape> collisionCache;

    @Inject(method = "<clinit>", at = @At("TAIL"))
    private static void dimparallel_factory$publishShapes(CallbackInfo ci) {
        cache = new ConcurrentHashMap<>(cache);
        collisionCache = new ConcurrentHashMap<>(collisionCache);
    }
}
