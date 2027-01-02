package probe;

import java.util.*;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Disposable worlds only. A real midnight refresh with exactly one fermentation box per level. */
@EventBusSubscriber(modid = "flush_probe")
public final class OptionalProbe {
    private static int tick;
    private static final BlockPos POS = new BlockPos(5, 65, 8);
    private static final Map<Level, Object> boxes = new IdentityHashMap<>();

    private static Method hook(Class<?> owner, String suffix) {
        var method = Arrays.stream(owner.getDeclaredMethods()).filter(m -> m.getName().endsWith(suffix))
                .findFirst().orElseThrow();
        method.setAccessible(true);
        return method;
    }

    private static Object reference(Class<?> type) {
        var value = new AtomicReference<>();
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (method.getName().equals("set")) {
                value.set(args[0]);
                return null;
            }
            return value.get();
        });
    }

    // Exercise the merged callbacks in memory, without requests to either external service.
    private static void testPlaylist(Class<?> owner) throws Exception {
        var field = owner.getField("SONGS");
        var before = field.get(null);
        var build = hook(owner, "$dimparallel_factory$build");
        var publish = hook(owner, "$dimparallel_factory$publish");
        var first = reference(build.getParameterTypes()[1]);
        var second = reference(build.getParameterTypes()[1]);
        try {
            Object staged = build.invoke(null, null, first);
            boolean isolated = staged == build.invoke(null, null, first)
                    && staged != build.invoke(null, null, second) && staged != before && field.get(null) == before;
            boolean published = publish.invoke(null, null, first) == staged && field.get(null) == staged;
            System.out.println("PLAYLIST_" + (isolated && published ? "PASS" : "FAIL"));
        } finally {
            field.set(null, before);
        }
    }

    private static void testRequests(Class<?> owner) throws Exception {
        var claim = hook(owner, "$dimparallel_factory$alreadyRequested");
        var finish = hook(owner, "$dimparallel_factory$alreadyAdded");
        var pending = ConcurrentHashMap.newKeySet();
        var key = ResourceLocation.parse("probe:local");
        Callable<Boolean> work = () -> !(boolean) claim.invoke(null, pending, key, null)
                && (boolean) finish.invoke(null, pending, key, null);
        int loaders = 0;
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (var result : pool.invokeAll(Collections.nCopies(128, work))) {
                if (result.get()) {
                    loaders++;
                }
            }
        }
        System.out.println("FURNITURE_" + (loaders == 1 && pending.size() == 1 ? "PASS" : "FAIL") + " winners=" + loaders);
    }

    @SubscribeEvent
    public static void pre(ServerTickEvent.Pre event) throws Exception {
        var server = event.getServer();
        if (++tick == 19 && ModList.get().isLoaded("bakeries")) {
            var box = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("bakeries:fermentation_box"));
            for (var level : server.getAllLevels()) {
                if (level.dimension().location().getPath().startsWith("factory/")) {
                    level.setBlockAndUpdate(POS, box.defaultBlockState());
                    boxes.put(level, Objects.requireNonNull(level.getBlockEntity(POS)));
                }
            }
            server.overworld().setDayTime(23997L);
        }
        if (tick == 24 && !boxes.isEmpty()) {
            int stable = 0;
            var results = new HashSet<Integer>();
            for (var entry : boxes.entrySet()) {
                var box = entry.getValue();
                var level = entry.getKey();
                int stored = (int) box.getClass().getMethod("getTemperature").invoke(box);
                int real = (int) box.getClass().getMethod("getNowTemperature", Level.class, BlockPos.class).invoke(box, level, POS);
                if (real == stored) {
                    stable++;
                }
                results.add(stored);
            }
            System.out.println("BAKERIES_" + (stable == 10 && results.size() > 1 ? "PASS" : "FAIL")
                + " stable=" + stable + " temperatures=" + results + " time=" + boxes.keySet().iterator().next().getDayTime());
        }
        if (tick == 32 && ModList.get().isLoaded("createfurnitureseats")) {
            var bridge = Class.forName("dev.example.createfurnitureseats.SableSeatBridge");
            boolean guarded = true;
            for (String name : List.of("initReflection", "initNativeUnusualSeatClasses", "getNativeRefurbishedSeatClass",
                    "getNativeAdditionalLogisticsSeatClass")) {
                var method = bridge.getDeclaredMethod(name);
                guarded &= java.lang.reflect.Modifier.isSynchronized(method.getModifiers());
                method.setAccessible(true);
                method.invoke(null);
            }
            System.out.println("SEAT_INITIALIZERS_GUARDED " + guarded);
        }
        if (tick == 36 && ModList.get().isLoaded("immersive_furniture")) {
            var manager = Class.forName("net.conczin.immersive_furniture.data.FurnitureDataManager");
            var requests = manager.getField("REQUESTED_DATA").get(null);
            System.out.println("FURNITURE_SET " + requests.getClass().getName());
            if (Arrays.stream(manager.getDeclaredMethods()).anyMatch(m -> m.getName().endsWith("$dimparallel_factory$alreadyRequested"))) {
                testRequests(manager);
            }
        }
        if (tick == 37 && ModList.get().isLoaded("netmusic")) {
            var cls = Class.forName("com.github.tartaricacid.netmusic.config.MusicListManage");
            int flags = cls.getField("SONGS").getModifiers();
            System.out.println("SONGS_VOLATILE " + java.lang.reflect.Modifier.isVolatile(flags));
            if (Modifier.isVolatile(flags)) {
                testPlaylist(cls);
            }
        }
        if (tick == 38 && ModList.get().isLoaded("modernfix")) {
            var method = hook(net.minecraft.world.entity.ambient.Bat.class, "$modernfix$useCachedLocalDate");
            System.out.println("BAT_DATE_GUARDED " + (Modifier.isSynchronized(method.getModifiers())
                    && method.invoke(null) instanceof java.time.LocalDate));
        }
    }
}
