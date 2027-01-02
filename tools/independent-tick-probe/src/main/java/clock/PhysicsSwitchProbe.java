package clock;

import static clock.ClockProbe.*;
import cn.disy920.dimparallel_factory.core.IndependentFactories;
import cn.disy920.dimparallel_factory.factory.FactoryLevelData;
import cn.disy920.dimparallel_factory.factory.FactoryPhysicsPolicy;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

final class PhysicsSwitchProbe {
    static volatile ServerLevel empty, legacy;
    static final AtomicInteger calls = new AtomicInteger(), other = new AtomicInteger();
    static final AtomicInteger attempts = new AtomicInteger(), legacyAttempts = new AtomicInteger();
    static int queued, legacyQueued;
    static int before, start, old;
    static long time, legacyTime;
    static UUID id;
    static double height;

    static void enter(Level world) {
        if (world == empty) calls.incrementAndGet();
        if (world == legacy) other.incrementAndGet();
    }

    static void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "factory physics " + command);
    }

    static void tick(MinecraftServer server) throws java.io.IOException {
        var checkpoint = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("frozen.txt");
        boolean restore = mode.endsWith("-restore");
        if (ticks == 8) {
            var service = FactoryRuntime.require(server);
            empty = load(server, service.ensureOwned(new UUID(17, 1)));
            legacy = load(server, service.ensureOwned(new UUID(17, 2)));
        }
        if (ticks == 80) {
            IndependentFactories.quiesce(server);
            before = calls.get();
            if (restore) {
                if (!FactoryPhysicsPolicy.disabled(empty) || before != 0) throw new AssertionError("switch not restored");
            } else {
                if (before < 5 || FactoryPhysicsPolicy.disabled(empty)) throw new AssertionError("no active baseline");
                FactoryPhysics.assemble(server, legacy);
                run(server, "off");
            }
        }
        if (ticks == 90) {
            IndependentFactories.quiesce(server);
            if (!FactoryPhysicsPolicy.disabled(empty) || FactoryPhysicsPolicy.disabled(server.overworld()))
                throw new AssertionError("wrong switch scope");
            var pos = new BlockPos(7,86,7);
            empty.setBlockAndUpdate(pos, Blocks.IRON_BLOCK.defaultBlockState());
            var source = server.createCommandSourceStack().withLevel(empty);
            var dispatcher = server.getCommands().getDispatcher();
            var cmd = Arrays.stream(dispatcher.getAllUsage(dispatcher.getRoot().getChild("sable"), source, false))
                .filter(u -> u.contains("assemble area <from> <to>")).findFirst().orElseThrow();
            server.getCommands().performPrefixedCommand(source, "sable " + cmd.replace("<from>", "7 86 7").replace("<to>", "7 86 7"));
            if (!empty.getBlockState(pos).is(Blocks.IRON_BLOCK) || SubLevelContainer.getContainer(empty).getLoadedCount()!=0)
                throw new AssertionError("assembly changed blocks");
            var ship = SubLevelContainer.getContainer(legacy).getAllSubLevels().getFirst();
            id = ship.getUniqueId();
            height = ship.logicalPose().position().y();
            if (restore) {
                var state = Files.readAllLines(checkpoint);
                if (!id.toString().equals(state.getFirst()) || Math.abs(height - Double.parseDouble(state.getLast())) > 0.001
                        || legacyAttempts.get() != 0 || other.get() != 0) throw new AssertionError("frozen restart");
            }
            legacyTime = legacy.getGameTime();
            queued = attempts.get();
            legacyQueued = legacyAttempts.get();
            start = calls.get();
            old = other.get();
            time = empty.getGameTime();
            run(server, "status");
        }
        if (ticks == 170) {
            IndependentFactories.quiesce(server);
            long advanced = empty.getGameTime()-time;
            int locked = calls.get()-start;
            int preserved = SubLevelContainer.getContainer(legacy).getLoadedCount();
            var ship = SubLevelContainer.getContainer(legacy).getSubLevel(id);
            if (ship == null || height != ship.logicalPose().position().y() || legacy.getGameTime()-legacyTime < 10
                    || !((FactoryLevelData)legacy.getLevelData()).skippingPhysics()) throw new AssertionError("moved during freeze");
            log("SWITCH restore="+restore+" before="+before+" ticks="+advanced+" locked="+locked
                +" attempts="+(attempts.get()-queued)+" legacyAttempts="+(legacyAttempts.get()-legacyQueued)
                +" id="+id+" height="+height+" legacy="+preserved+" legacyTicks="+(other.get()-old));
            if (advanced<10 || attempts.get()!=queued || legacyAttempts.get()!=legacyQueued || locked!=0 || !((FactoryLevelData)empty.getLevelData()).skippingPhysics()
                    || preserved!=1 || other.get()!=old) throw new AssertionError("unsafe bypass");
            if (mode.equals("managed-physics-switch")) {
                Files.writeString(checkpoint, id+"\n"+height);
                saveAndStop(server);
                return;
            }
            run(server,"on");
        }
        if (ticks == 195) {
            IndependentFactories.quiesce(server);
            if (FactoryPhysicsPolicy.disabled(empty) || attempts.get()<=queued || calls.get()<=start) throw new AssertionError("no resume");
            if (restore) FactoryPhysics.assemble(server,empty);
            var ship = SubLevelContainer.getContainer(legacy).getSubLevel(id);
            if (ship == null || !(ship.logicalPose().position().y() < height - 0.1)
                    || legacyAttempts.get() <= legacyQueued || other.get() <= old) throw new AssertionError("still frozen");
            log("SWITCH resumed="+(calls.get()-start)+" height="+ship.logicalPose().position().y());
            run(server,"off");
        }
        if (ticks == 200) saveAndStop(server);
    }

    static void saveAndStop(MinecraftServer server) {
        if (!server.saveEverything(false,true,true)) throw new AssertionError("save failed");
        log("DONE");
        server.halt(false);
    }
}
