package probe;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import dev.ryanhcode.sable.physics.config.FloatingBlockMaterialDataHandler;
import dev.ryanhcode.sable.physics.floating_block.FloatingBlockMaterial;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/** Hold the real data-pack listener at its first read and query the published table from a worker. */
final class MaterialReloadProbe extends FloatingBlockMaterialDataHandler.ReloadListener {
    static void verify(List<ServerLevel> levels) throws ReflectiveOperationException {
        var level = levels.get(3);
        var server = level.getServer();
        var previous = new HashMap<>(FloatingBlockMaterialDataHandler.allMaterials);
        var key = ResourceLocation.fromNamespaceAndPath("voxel_probe", "sample");
        var first = new FloatingBlockMaterial(true, false, true, 2, 2, .4, .02, .3, .01);
        var second = new FloatingBlockMaterial(true, false, true, 3, 2, .4, .02, .3, .01);
        var listener = new MaterialReloadProbe();
        var complete = new AtomicBoolean();
        var stopped = new IllegalStateException("intentional aborted reload");
        try {
            FloatingBlockMaterialDataHandler.addMaterial(key, first);
            var input = new LinkedHashMap<ResourceLocation, JsonElement>() {
                @Override public Set<Map.Entry<ResourceLocation, JsonElement>> entrySet() {
                    complete.set(DimensionTickCoordinator.onIdleLevel(level, () ->
                        DimensionTickCoordinator.isParallelThread() && first.equals(FloatingBlockMaterialDataHandler.allMaterials.get(key))
                            && previous.entrySet().stream().allMatch(e -> e.getValue().equals(
                                FloatingBlockMaterialDataHandler.allMaterials.get(e.getKey())))));
                    return super.entrySet();
                }
            };
            input.put(key, FloatingBlockMaterial.CODEC.encodeStart(JsonOps.INSTANCE, second).getOrThrow());
            listener.apply(input, server.getResourceManager(), server.getProfiler());
            boolean published = FloatingBlockMaterialDataHandler.allMaterials.equals(Map.of(key, second));
            try {
                listener.apply(new LinkedHashMap<ResourceLocation, JsonElement>() {
                    @Override public Set<Map.Entry<ResourceLocation, JsonElement>> entrySet() {
                        throw stopped;
                    }
                }, server.getResourceManager(), server.getProfiler());
                throw new AssertionError("missing reload failure");
            } catch (IllegalStateException expected) {
                if (expected != stopped) {
                    throw expected;
                }
            }
            boolean preserved = FloatingBlockMaterialDataHandler.allMaterials.equals(Map.of(key, second));
            System.out.println("MATERIAL_RELOAD previous=" + complete + " published=" + published + " preserved=" + preserved);
            if (!complete.get() || !published || !preserved) {
                throw new AssertionError("incomplete floating material table");
            }
            var stable = FloatingBlockMaterialDataHandler.allMaterials;
            var jobs = levels.stream().map(world -> DimensionTickCoordinator.submitIdleLevel(world, () -> {
                int index = levels.indexOf(world);
                for (int n = 0; n < 32; n++) {
                    FloatingBlockMaterialDataHandler.addMaterial(
                        ResourceLocation.fromNamespaceAndPath("voxel_probe", "material_" + index + "_" + n), first);
                }
                return null;
            })).toArray(CompletableFuture<?>[]::new);
            IndependentFactories.await(CompletableFuture.allOf(jobs));
            var full = FloatingBlockMaterialDataHandler.allMaterials;
            FloatingBlockMaterialDataHandler.clearMaterials();
            if (!java.lang.reflect.Modifier.isVolatile(FloatingBlockMaterialDataHandler.class.getField("allMaterials").getModifiers())
                    || !stable.equals(Map.of(key, second)) || full.size() != 1 + 32 * levels.size()
                    || !FloatingBlockMaterialDataHandler.allMaterials.isEmpty()) {
                throw new AssertionError("material snapshot mutated or simultaneous addition lost");
            }
            System.out.println("MATERIAL_WRITES added=" + (full.size() - 1) + " snapshots=stable");
        } finally {
            FloatingBlockMaterialDataHandler.clearMaterials();
            previous.forEach(FloatingBlockMaterialDataHandler::addMaterial);
        }
    }
}
