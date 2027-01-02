package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.MagnetMoment;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.blocks.redstone_magnet.RedstoneMagnetBlockEntity", remap = false)
abstract class SimulatedMagnetParticlesMixin {
    @Shadow @Final private HashSet<?> particleEmitters;
    @Shadow protected int signalStrength;
    @Unique private volatile MagnetMoment dimparallel_factory$visualMoment;

    // Adjacent emitters often visit the same source. Only reuse the local moment, never
    // the moving structure's orientation, position, neighbourhood or force pair.
    @WrapOperation(method = "spawnParticles", require = 1, at = @At(value = "INVOKE",
        target = "Ldev/simulated_team/simulated/content/blocks/redstone_magnet/RedstoneMagnetBlockEntity;setMagneticMoment(Lorg/joml/Vector3d;)Lorg/joml/Vector3d;"))
    private Vector3d dimparallel_factory$readMoment(@Coerce Object source, Vector3d out, Operation<Vector3d> original) {
        var entity = (BlockEntity) source;
        if (!(entity.getLevel() instanceof ServerLevel level) || source.getClass() != SimulatedMagnetParticlesMixin.class) {
            return original.call(source, out);
        }
        var magnet = (SimulatedMagnetParticlesMixin) source;
        var state = entity.getBlockState();
        int signal = magnet.signalStrength;
        long tick = level.getGameTime();
        var cached = magnet.dimparallel_factory$visualMoment;
        if (cached != null && cached.matches(tick, state, signal)) {
            return cached.copyTo(out);
        }
        var result = original.call(source, out);
        magnet.dimparallel_factory$visualMoment = new MagnetMoment(tick, state, signal, result.x, result.y, result.z);
        return result;
    }

    // Before the first magnet registers in a level, findNearby returns List.of().
    // spawnParticles appends the source itself, even if it has no neighbours.
    @ModifyExpressionValue(method = "spawnParticles", require = 1, at = @At(value = "INVOKE",
        target = "Ldev/simulated_team/simulated/content/blocks/redstone_magnet/MagnetMap;findNearby(Ldev/simulated_team/simulated/util/SimMovementContext;)Ljava/util/List;"))
    private List<?> dimparallel_factory$includeSelf(List<?> nearby) {
        return nearby.isEmpty() ? new ArrayList<>(1) : nearby;
    }

    // Simulated 1.3.2 transforms the spawn point into world space here. The first vector
    // is just random jitter. The actual force pair lookup in tick() must always run.
    @Inject(method = "spawnParticles", cancellable = true, require = 1, at = @At(value = "FIELD", ordinal = 0,
        target = "Ldev/simulated_team/simulated/content/blocks/redstone_magnet/RedstoneMagnetBlockEntity;nearbyMagnetPositions:Ljava/util/HashMap;"))
    private void dimparallel_factory$checkViewers(CallbackInfo ci, @Local(ordinal = 1) Vector3d origin) {
        // Live emitters share the magnet's map. Preserve its refresh until they finish.
        if (!particleEmitters.isEmpty() || !origin.isFinite()
                || !(((BlockEntity) (Object) this).getLevel() instanceof ServerLevel level)) {
            return;
        }
        // Normal packets reach 32 blocks. Allow extra room for the trajectory and moving viewers.
        for (var player : level.players()) {
            if (player.distanceToSqr(origin.x, origin.y, origin.z) <= 64.0 * 64.0) {
                return;
            }
        }
        // The only remaining random draw in spawnParticles is the lifetime.
        level.random.nextFloat();
        ci.cancel();
    }
}

@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.content.blocks.redstone_magnet.RedstoneMagnetBlockEntity$MagnetParticleEmitter", remap = false)
abstract class SimulatedMagnetScratchMixin {}
