package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The toolgun polls all worlds every 40 ticks, and every disabled ship on every Post. */
@Pseudo
@Mixin(targets = "com.enxv.aeronauticsstructuretool.server.SubLevelCollisionToggleManager", remap = false)
abstract class SableToolgunAccessMixin {
    @Shadow private int discoveryCooldown;
    @Shadow private void discoverPersistedDisabledSubLevels(ServerTickEvent.Post event) {
        throw new AssertionError();
    }
    @Unique private Set<ResourceKey<Level>> dimparallel_factory$pending = Set.of();

    @Inject(method = "onServerTickPost", at = @At("HEAD"))
    private void dimparallel_factory$retry(ServerTickEvent.Post event, CallbackInfo ci) {
        // The original decrements before checking. Let a due full scan include the retries.
        if (discoveryCooldown > 1 && !dimparallel_factory$pending.isEmpty()) {
            discoverPersistedDisabledSubLevels(event);
        }
    }

    @ModifyExpressionValue(method = "discoverPersistedDisabledSubLevels", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/MinecraftServer;getAllLevels()Ljava/lang/Iterable;", remap = true))
    private Iterable<ServerLevel> dimparallel_factory$scanIdle(Iterable<ServerLevel> levels) {
        if (!IndependentFactories.enabled() && dimparallel_factory$pending.isEmpty()) {
            return levels;
        }
        var ready = new ArrayList<ServerLevel>();
        var retry = new HashSet<ResourceKey<Level>>();
        for (var level : levels) {
            if (discoveryCooldown > 0 && !dimparallel_factory$pending.contains(level.dimension())) {
                continue;
            }
            if (IndependentFactories.deferWhileBusy(level)) {
                retry.add(level.dimension());
            } else {
                ready.add(level);
            }
        }
        dimparallel_factory$pending = retry;
        return ready;
    }
}

// A missing world would mean "discard this entry" to these managers. Only visit ready
// entries, keeping each live Map.Entry so that the manager's setValue still takes effect.
@Pseudo
@Mixin(targets = {
    "com.enxv.aeronauticsstructuretool.server.SubLevelCollisionToggleManager",
    "com.enxv.aeronauticsstructuretool.compat.drivebywire.DriveByWireWorldSourceRefreshManager"
}, remap = false)
abstract class SableToolgunEntriesMixin {
    @WrapOperation(method = {"reconcileActiveStates", "onServerTickPost"}, require = 1, at = @At(value = "INVOKE",
        target = "Ljava/util/Set;iterator()Ljava/util/Iterator;"))
    private Iterator<?> dimparallel_factory$readyStates(Set<Map.Entry<?, ?>> entries,
            Operation<Iterator<?>> original, @Share("deferred") LocalRef<Set<?>> live) {
        if (IndependentFactories.enabled() && !entries.isEmpty()) {
            var ready = entries.stream().filter(entry -> {
                if (entry.getValue() instanceof SableToolgunStateAccessor state) {
                    return !IndependentFactories.deferWhileBusy(state.dimparallel_factory$collisionLevel());
                }
                return !(entry.getKey() instanceof SableToolgunSourceAccessor source)
                    || !IndependentFactories.deferWhileBusy(source.dimparallel_factory$sourceDimension());
            }).toList();
            if (ready.size() < entries.size()) {
                live.set(entries);
                return ready.iterator();
            }
        }
        return original.call(entries);
    }

    // The original discards stale states via Iterator.remove. While iterating the filtered copy
    // remove the corresponding live entry, leaving deferred worlds in the manager for next Post.
    @WrapOperation(method = {"reconcileActiveStates", "onServerTickPost"}, require = 3, at = @At(value = "INVOKE",
        target = "Ljava/util/Iterator;remove()V"))
    private void dimparallel_factory$removeState(Iterator<?> iterator, Operation<Void> original,
            @Local Map.Entry<?, ?> entry, @Share("deferred") LocalRef<Set<?>> live) {
        if (live.get() != null) {
            live.get().remove(entry);
        } else {
            original.call(iterator);
        }
    }
}
