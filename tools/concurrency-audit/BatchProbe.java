package probe;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Companion to the disposable ten-world DeployerProbe. Never install this probe on a live server. */
@EventBusSubscriber(modid = "flush_probe")
public class BatchProbe {
    private static final Map<ServerLevel, BlockPos> positions = new IdentityHashMap<>();
    private static final String API = "dev.eriksonn.aeronautics.api.levitite_blend_crystallization.";
    private static int tick;

    @SubscribeEvent
    public static void pre(ServerTickEvent.Pre event) throws Exception {
        tick++;
        if (tick == 65) {
            // AeroNeoForgeCommonEvents runs on ServerTickEvent.Post. Its relative ordering
            // with another Post listener varies with the loaded set of mods.
            verify(event);
        }
        if (tick != 64) {
            return;
        }
        var type = Class.forName(API + "CrystalPropagationContext");
        var manager = Class.forName(API + "LevititeCrystallizerManager");
        var add = manager.getMethod("addTicker", Level.class, BlockPos.class, int.class, boolean.class, boolean.class, type);
        var provider = Class.forName("dev.eriksonn.aeronautics.index.AeroRegistries")
            .getField("LEVITITE_CRYSTAL_PROPAGATION_CONTEXT").get(null);
        Registry<?> registry = (Registry<?>) Class.forName("foundry.veil.platform.registry.RegistrationProvider")
            .getMethod("asVanillaRegistry").invoke(provider);
        var context = registry.iterator().next();
        for (ServerLevel level : event.getServer().getAllLevels()) {
            if (level.dimension().location().getPath().startsWith("factory/")) {
                BlockPos pos = new BlockPos(positions.size() + 1, 68, 4);
                positions.put(level, pos);
                add.invoke(null, level, pos, 5, false, false, context);
            }
        }
        System.out.println("BATCH_ENQUEUED " + positions.size());
    }

    private static void verify(ServerTickEvent.Pre event) throws Exception {
        var manager = Class.forName(API + "LevititeCrystallizerManager");
        var read = manager.getMethod("getTickedPositions", Level.class);
        int correct = 0;
        for (var entry : positions.entrySet()) {
            var actual = (Set<?>) read.invoke(null, entry.getKey());
            if (actual.equals(Set.of(entry.getValue()))) {
                correct++;
            } else {
                var owner = (cn.disy920.dimparallel_factory.core.LevelBatches.Owner) entry.getKey();
                System.out.println("BATCH_DIFF expected=" + entry.getValue() + " actual=" + actual
                    + " pending=" + owner.dimparallel_factory$batches().pending().size());
            }
        }
        System.out.println("BATCH_" + (correct == 10 ? "PASS" : "FAIL") + " correct=" + correct);
        for (String name : List.of("squeek.appleskin.network.SyncHandler#lastSaturationLevels",
                "com.yision.fluidlogistics.content.fluids.fluidPump.FluidPumpNetworkUpdater#LOADED_FLUID_PUMPS",
                API + "LevititeCrystallizerManager#tickers",
                "dan200.computercraft.shared.peripheral.monitor.MonitorWatcher#watching",
                "dan200.computercraft.shared.util.TickScheduler#delayed",
                "dev.ftb.mods.ftbchunks.PlayerNotifier#lastNotified",
                "com.hlysine.create_power_loader.content.ChunkLoadManager#unforceQueue")) {
            var field = Class.forName(name.split("#")[0]).getDeclaredField(name.split("#")[1]);
            field.setAccessible(true);
            System.out.println("TABLE " + field.getName() + " " + field.get(null).getClass().getName());
        }
        Class.forName("dev.ftb.mods.ftbquests.util.PlayerInventorySummary");
        Class.forName("dev.ryanhcode.offroad.content.blocks.wheel_mount.WheelMountBlockEntity");
        Class.forName("dev.qwxon.tracks.content.blocks.sable_track.SableTrackBlockEntity");
        if (net.neoforged.fml.ModList.get().isLoaded("createlazytick")) {
            Class.forName("com.simibubi.create.content.kinetics.crafter.RecipeGridHandler");
        }
        if (net.neoforged.fml.ModList.get().isLoaded("create_pattern_schematics")) {
            Class.forName("com.simibubi.create.content.schematics.SchematicInstances");
            var printer = new com.simibubi.create.content.schematics.SchematicPrinter();
            printer.loadSchematic(net.minecraft.world.item.ItemStack.EMPTY, event.getServer().overworld(), false);
            System.out.println("PRINTER_LOADED");
        }
        var method = Class.forName("io.github.nbcss.createfactorycontroller.content.promise.PromiseCounts")
            .getMethod("owned", UUID.class, String.class, long.class);
        System.out.println("PROMISE_GUARD " + java.lang.reflect.Modifier.isSynchronized(method.getModifiers()));
        if (net.neoforged.fml.ModList.get().isLoaded("railways")) {
            for (String type : List.of("entity.Carriage", "entity.CarriageContraptionEntity", "entity.Navigation",
                    "entity.TravellingPoint", "graph.TrackEdge", "signal.SignalPropagator", "track.TrackBlock")) {
                Class.forName("com.simibubi.create.content.trains." + type);
            }
            Class.forName("com.railwayteam.railways.content.roller_extensions.TrackReplacePaver");
            Class.forName("net.minecraft.world.entity.projectile.LargeFireball");
            Class.forName("net.minecraft.world.level.EntityBasedExplosionDamageCalculator");
            System.out.println("RAIL_CLASSES_LOADED");
        }
        for (String entry : List.of(
                "createlazytick net.pinkcats.createlazytick.helper.RecipeCacheTool CrafterRecipeCache",
                "fabric_transfer_api_v1 org.sinytra.fabric.transfer_api.TransferApiNeoCompat CAPS",
                "exposure io.github.mortuusars.exposure.server.CameraInstances INSTANCES",
                "ferritecore malte0811.ferritecore.impl.BlockStateCacheImpl CACHE_COLLIDE",
                "placebo dev.shadowsoffire.placebo.util.PlaceboTaskQueue$Impl TASKS",
                "synaxis com.verr1.synaxis.foundation.input.tweak.TweakControllerServerRecorder RECORDED_INPUTS",
                "create_connected com.hlysine.create_connected.content.redstonelinkwildcard.LinkWildcardNetworkHandler transmitter_connections",
                "create_aeronautics_toolgun com.enxv.aeronauticsstructuretool.toolgun.constraint.ConstraintRuntimeRepository CONSTRAINTS",
                "create_aeronautics_automated_logistics net.sprocketgames.create_aeronautics_automated_logistics.cargo.CustomCargoEndpointSupport METHOD_CACHE")) {
            String[] p = entry.split(" ");
            if (net.neoforged.fml.ModList.get().isLoaded(p[0])) {
                var f = Class.forName(p[1]).getDeclaredField(p[2]);
                f.setAccessible(true);
                String actual = f.get(null).getClass().getName();
                System.out.println("TABLE " + p[2] + " " + actual);
                if (!Boolean.getBoolean("probe.oldBuild") && !actual.contains("Synchronized") && !actual.contains("Concurrent")) {
                    throw new AssertionError(entry + " unpatched");
                }
            }
        }
    }
}
