package criterionprobe;

import com.hlysine.create_connected.datagen.advancements.SimpleCCTrigger;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.foundation.advancement.SimpleCreateTrigger;
import dev.simulated_team.simulated.data.advancements.SimpleSimulatedTrigger;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import net.minecraft.advancements.CriterionTrigger;
import net.minecraft.advancements.CriterionTrigger.Listener;
import net.minecraft.advancements.CriterionTriggerInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.PlayerAdvancements;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** 在独立测试服运行，编译时需要 Create、Create Connected 和航空整合包内嵌的 Simulated JAR。 */
@Mod("criterionprobe")
public class AdvancementListenerProbe {
    public AdvancementListenerProbe() {
        NeoForge.EVENT_BUS.addListener(this::run);
    }

    private void run(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (server.getTickCount() != 10) {
            return;
        }
        var pool = Executors.newFixedThreadPool(8);
        try {
            var players = new FakePlayer[8];
            for (int i = 0; i < players.length; i++) {
                players[i] = new FakePlayer(server.overworld(), new GameProfile(UUID.randomUUID(), "Probe" + i));
            }
            var simulated = new TestSimulatedTrigger();
            check(pool, players, simulated, simulated::instance, simulated::count, simulated::trigger,
                callback -> new SimpleSimulatedTrigger.Instance(simulated.getId()) {
                    @Override
                    protected boolean test(List<Supplier<Object>> arguments) {
                        callback.run();
                        return false;
                    }
                });
            var create = new TestCreateTrigger();
            check(pool, players, create, create::instance, create::count, create::trigger,
                callback -> new SimpleCreateTrigger.Instance() {
                    @Override
                    protected boolean test(List<Supplier<Object>> arguments) {
                        callback.run();
                        return false;
                    }
                });
            var connected = new TestTrigger();
            check(pool, players, connected, connected::instance, connected::count, connected::trigger,
                callback -> new SimpleCCTrigger.Instance() {
                    @Override
                    protected boolean test(List<Supplier<Object>> arguments) {
                        callback.run();
                        return false;
                    }
                });
            System.out.println("CRITERION_PASS");
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.out.println("CRITERION_FAIL");
        } finally {
            pool.shutdownNow();
            server.halt(false);
        }
    }

    private static <T extends CriterionTriggerInstance> void check(ExecutorService pool, FakePlayer[] players,
            CriterionTrigger<T> trigger, Supplier<T> instance, ToIntFunction<PlayerAdvancements> count,
            Consumer<FakePlayer> fire, Function<Runnable, T> predicateFactory) throws Exception {
        var start = new CountDownLatch(1);
        var futures = new java.util.ArrayList<java.util.concurrent.Future<?>>();
        for (var player : players) {
            futures.add(pool.submit(() -> {
                await(start);
                var listener = new Listener<>(instance.get(), null, "probe");
                for (int i = 0; i < 5000; i++) {
                    trigger.addPlayerListener(player.getAdvancements(), listener);
                    trigger.removePlayerListener(player.getAdvancements(), listener);
                }
                trigger.addPlayerListener(player.getAdvancements(), listener);
            }));
        }
        start.countDown();
        for (var task : futures) {
            task.get(30, TimeUnit.SECONDS);
        }
        for (var player : players) {
            if (count.applyAsInt(player.getAdvancements()) != 1) {
                throw new AssertionError("Lost a registered listener");
            }
            trigger.removePlayerListeners(player.getAdvancements());
        }

        var entered = new CountDownLatch(1);
        var removed = new CountDownLatch(1);
        var tracker = players[0].getAdvancements();
        var predicate = predicateFactory.apply(() -> {
            entered.countDown();
            await(removed);
        });
        var first = new Listener<T>(predicate, null, "first");
        var second = new Listener<T>(predicate, null, "second");
        trigger.addPlayerListener(tracker, first);
        trigger.addPlayerListener(tracker, second);
        var edit = pool.submit(() -> {
            await(entered);
            trigger.removePlayerListener(tracker, first);
            removed.countDown();
        });
        fire.accept(players[0]);
        edit.get(10, TimeUnit.SECONDS);
        if (count.applyAsInt(tracker) != 1) {
            throw new AssertionError("Removal was lost during trigger");
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("Timed out in listener callback");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private static final class TestSimulatedTrigger extends SimpleSimulatedTrigger {
        TestSimulatedTrigger() {
            super(ResourceLocation.parse("criterionprobe:parallel_listener_probe"));
        }

        int count(PlayerAdvancements tracker) {
            return listeners.getOrDefault(tracker, java.util.Set.of()).size();
        }
    }

    private static final class TestCreateTrigger extends SimpleCreateTrigger {
        TestCreateTrigger() {
            super("parallel_listener_probe");
        }

        int count(PlayerAdvancements tracker) {
            return listeners.getOrDefault(tracker, java.util.Set.of()).size();
        }
    }

    private static final class TestTrigger extends SimpleCCTrigger {
        TestTrigger() {
            super("parallel_listener_probe");
        }

        int count(PlayerAdvancements tracker) {
            return listeners.getOrDefault(tracker, java.util.Set.of()).size();
        }
    }
}
