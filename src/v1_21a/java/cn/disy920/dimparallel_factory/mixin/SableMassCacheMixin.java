package cn.disy920.dimparallel_factory.mixin;

import it.unimi.dsi.fastutil.ints.Int2ObjectFunction;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The default center function is a singleton shared by assembly and ordinary plot edits. */
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.physics.mass.MassTracker$1", remap = false)
abstract class SableMassCacheMixin {
    @Unique
    private final ConcurrentHashMap<BlockState, Vector3dc> dimparallel_factory$centers = new ConcurrentHashMap<>();

    @Redirect(method = "apply(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/level/block/state/BlockState;)Lorg/joml/Vector3dc;",
        at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/ints/Int2ObjectOpenHashMap;computeIfAbsent(ILit/unimi/dsi/fastutil/ints/Int2ObjectFunction;)Ljava/lang/Object;"))
    private Object dimparallel_factory$center(Int2ObjectOpenHashMap<Vector3dc> unused, int hash,
            Int2ObjectFunction<Vector3dc> calculate, BlockGetter level, BlockState state) {
        // Key by state so that two states with the same hash cannot share a center.
        var cached = dimparallel_factory$centers.get(state);
        if (cached != null) {
            return cached;
        }
        // Shape and custom center callbacks may re-enter Sable. Never run them under a map lock.
        var center = calculate.get(hash);
        if (center == null) {
            return null;
        }
        var existing = dimparallel_factory$centers.putIfAbsent(state, center);
        return existing != null ? existing : center;
    }
}
