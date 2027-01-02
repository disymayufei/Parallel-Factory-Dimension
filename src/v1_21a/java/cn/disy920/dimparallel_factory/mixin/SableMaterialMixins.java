package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.ryanhcode.sable.physics.config.FloatingBlockMaterialDataHandler;
import dev.ryanhcode.sable.physics.floating_block.FloatingBlockMaterial;
import java.util.HashMap;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// The public field has a concrete HashMap descriptor. Publish snapshots so block lookups and
// initial player sync can keep reading an old table without holding a lock across game code.
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.physics.config.FloatingBlockMaterialDataHandler", remap = false)
abstract class SableMaterialTableMixin {
    @Shadow public static HashMap<ResourceLocation, FloatingBlockMaterial> allMaterials;

    @WrapOperation(method = "addMaterial", at = @At(value = "INVOKE",
        target = "Ljava/util/HashMap;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
    private static Object dimparallel_factory$add(HashMap<?, ?> ignored, Object key, Object value, Operation<Object> put) {
        synchronized (FloatingBlockMaterialDataHandler.class) {
            var copy = new HashMap<>(allMaterials);
            var old = put.call(copy, key, value);
            allMaterials = copy;
            return old;
        }
    }

    @Redirect(method = "clearMaterials", at = @At(value = "INVOKE", target = "Ljava/util/HashMap;clear()V"))
    private static void dimparallel_factory$clear(HashMap<?, ?> ignored) {
        synchronized (FloatingBlockMaterialDataHandler.class) {
            allMaterials = new HashMap<>();
        }
    }
}

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.physics.config.FloatingBlockMaterialDataHandler$ReloadListener", remap = false)
abstract class SableMaterialReloadMixin {
    @Unique private static final String APPLY = "apply(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;"
        + "Lnet/minecraft/util/profiling/ProfilerFiller;)V";

    @Redirect(method = APPLY, at = @At(value = "INVOKE", target = "Ljava/util/HashMap;clear()V"))
    private void dimparallel_factory$begin(HashMap<?, ?> ignored,
            @Share("materials") LocalRef<HashMap<ResourceLocation, FloatingBlockMaterial>> pending) {
        pending.set(new HashMap<>());
    }

    @Redirect(method = APPLY, at = @At(value = "INVOKE",
        target = "Ldev/ryanhcode/sable/physics/config/FloatingBlockMaterialDataHandler;addMaterial("
            + "Lnet/minecraft/resources/ResourceLocation;Ldev/ryanhcode/sable/physics/floating_block/FloatingBlockMaterial;)V"))
    private void dimparallel_factory$collect(ResourceLocation id, FloatingBlockMaterial material,
            @Share("materials") LocalRef<HashMap<ResourceLocation, FloatingBlockMaterial>> pending) {
        pending.get().put(id, material);
    }

    // Only a normal return replaces the previous snapshot. An aborted reload publishes nothing.
    @Inject(method = APPLY, at = @At("RETURN"))
    private void dimparallel_factory$publish(CallbackInfo ci,
            @Share("materials") LocalRef<HashMap<ResourceLocation, FloatingBlockMaterial>> pending) {
        synchronized (FloatingBlockMaterialDataHandler.class) {
            FloatingBlockMaterialDataHandler.allMaterials = pending.get();
        }
    }
}
