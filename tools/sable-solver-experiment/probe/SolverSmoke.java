package clock;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;

/** Run only in a fresh throwaway game directory with the existing managed-physics test. */
final class SolverSmoke {
    private static final boolean REPEAT = Files.isRegularFile(Path.of(".repeat-drops"));
    private static final int HULLS = Files.isRegularFile(Path.of(".double-decks")) ? 128 : 64;

    static void tick(MinecraftServer server, int tick) throws java.io.IOException {
        if (!"disposable".equals(System.getProperty("clock.probe"))
                || !Files.isRegularFile(Path.of(".solver-test-marker"))
                || server.getPlayerCount()!=0) {
            throw new IllegalStateException("Dedicated disposable probe only");
        }
        var level=server.overworld();
        boolean recover=ClockProbe.mode.equals("managed-physics-recover");
        if (recover || ClockProbe.mode.equals("managed-physics-soak")) {
            if ((recover && tick==90) || (tick>=590 && (tick-90)%500==0)) {
                NativeAccessAudit.verify(tick);
                double expected=REPEAT ? 137.5 : 146.5;
                var ids=SubLevelContainer.getContainer(level).getAllSubLevels().stream()
                        .filter(ship -> {
                            var p=ship.logicalPose().position();
                            return p.x()>16 && p.z()>16 && Math.abs(p.y()-expected)<0.1;
                        })
                        .map(ship -> ship.getUniqueId().toString()).sorted().toList();
                if (ids.size()!=HULLS || ids.stream().distinct().count()!=HULLS) {
                    throw new AssertionError("missing or duplicate deck at tick "+tick);
                }
                var file=server.getWorldPath(LevelResource.ROOT).resolve("deck-ids.txt");
                if (!recover && tick==590) {
                    Files.write(file,ids,java.nio.file.StandardOpenOption.CREATE_NEW);
                } else if (!Files.readAllLines(file).equals(ids)) {
                    throw new AssertionError("deck identity changed at tick "+tick);
                }
                ClockProbe.log("SOLVER stable="+ids.size()+" restored="+recover+" tick="+tick);
            }
            if (recover) {
                return;
            }
        }
        if (tick==20 || tick==105 || tick==200) {
            NativeAccessAudit.verify(tick);
        }
        if (tick==20) {
            for (int i=0;i<HULLS;i++) {
                level.setChunkForced(1+i%8,1+i/8,true);
            }
        }
        if (tick>=95 && tick<103) {
            var source=server.createCommandSourceStack().withLevel(level);
            var dispatcher=server.getCommands().getDispatcher();
            var cmd=Arrays.stream(dispatcher.getAllUsage(dispatcher.getRoot().getChild("sable"),source,false))
                    .filter(u -> u.contains("assemble area <from> <to>")).findFirst().orElseThrow();
            int batch=HULLS/8;
            for (int i=(tick-95)*batch; i<(tick-94)*batch; i++) {
                int x=16*(1+i%8)+2;
                int z=16*(1+i/8)+5;
                for (var at:BlockPos.betweenClosed(x,145,z,x+11,145,z+5)) {
                    level.setBlockAndUpdate(at,Blocks.BEDROCK.defaultBlockState());
                    level.setBlockAndUpdate(at.above(3),Blocks.IRON_BLOCK.defaultBlockState());
                }
                var from=x+" 148 "+z;
                var to=(x+11)+" 148 "+(z+5);
                server.getCommands().performPrefixedCommand(source,"sable "+cmd.replace("<from>",from).replace("<to>",to));
            }
            ClockProbe.log("SOLVER hulls stage="+(tick-94)+" levels="+SubLevelContainer.getContainer(level).getAllSubLevels().size());
        }
        // Drop the decks again by removing one floor at a time.
        // The extended run needs at least 501 server ticks.
        if (REPEAT && tick>=210 && tick<=410 && (tick-210)%100==0) {
            int y=145-3*((tick-210)/100);
            for (int i=0;i<HULLS;i++) {
                int x=16*(1+i%8)+2;
                int z=16*(1+i/8)+5;
                for (var at:BlockPos.betweenClosed(x,y,z,x+11,y,z+5)) {
                    level.setBlockAndUpdate(at.below(3),Blocks.BEDROCK.defaultBlockState());
                    level.setBlockAndUpdate(at,Blocks.AIR.defaultBlockState());
                }
            }
        }
        if (REPEAT && tick>=216 && tick<=416 && (tick-216)%100==0) {
            if (!server.saveEverything(false,true,true)) {
                throw new AssertionError("failed mid-drop save");
            }
            ClockProbe.log("SOLVER mid-drop save tick="+tick);
        }
        if (tick==200 || (REPEAT && tick>=300 && tick<=500 && tick%100==0)) {
            if (tick>200) {
                NativeAccessAudit.verify(tick);
            }
            double expected=146.5-3*((tick-200)/100);
            var all=SubLevelContainer.getContainer(level).getAllSubLevels();
            int landed=0;
            for (var sub:all) {
                var p=sub.logicalPose().position();
                if (p.x()>16 && p.z()>16 && Math.abs(p.y()-expected)<0.1) {
                    landed++;
                }
            }
            ClockProbe.log("SOLVER overworld sublevels="+all.size()+" landed="+landed+" tick="+tick+" expectedY="+expected);
            if (all.size()!=HULLS+1 || landed!=HULLS) {
                throw new AssertionError("missing hull or unexpected resting height");
            }
        }
    }
}
