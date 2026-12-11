package navprobe;

import java.util.Arrays;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod("navigationprobe")
public class NavigationProbe {
    public static boolean counting;
    public static int constructed;
    private static volatile long checksum;
    private static final int LOOKUPS = 10_000;
    private static final int PATHS = 16;

    public NavigationProbe() {
        NeoForge.EVENT_BUS.addListener(this::run);
    }

    private static void check(boolean ok, String detail) {
        if (!ok) {
            throw new AssertionError(detail);
        }
    }

    private void run(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (server.getTickCount() != 35) {
            return;
        }
        try {
            var level = server.overworld();
            var origin = new BlockPos(-16000, 80, 16000);
            var points = new BlockPos[8];
            for (int i = 0; i < points.length; i++) {
                points[i] = origin.east(i * 16);
                check(level.getChunkSource().getChunkNow(points[i].getX() >> 4, points[i].getZ() >> 4) == null, "already loaded");
            }
            benchmark("lookups", () -> {
                var region = new PathNavigationRegion(level, origin, points[3]);
                long result = 0;
                for (int i = 0; i < LOOKUPS; i++) {
                    if (region.getBlockState(points[i % 8]).is(Blocks.VOID_AIR)) {
                        result++;
                    }
                }
                check(result == LOOKUPS, "unexpected block state");
                return result;
            });
            boolean patched = Boolean.getBoolean("nav.patched");
            var prior = new PathNavigationRegion(level, origin, points[3]);
            constructed = 0;
            counting = true;
            for (var pos : points) {
                check(prior.getBlockState(pos).is(Blocks.VOID_AIR) && prior.getFluidState(pos).isEmpty()
                    && prior.getBlockEntity(pos) == null, "missing state");
            }
            counting = false;
            if (Boolean.getBoolean("nav.direct")) {
                check(constructed == 0, "scalar reads created " + constructed + " empty chunks");
            }
            check(prior.getBlockState(origin.atY(level.getMaxBuildHeight())).is(Blocks.AIR), "out-of-height air");
            for (var pos : points) {
                var cp = new ChunkPos(pos);
                var first = (ChunkAccess)prior.getChunkForCollisions(cp.x, cp.z);
                check(first instanceof EmptyLevelChunk && first.getPos().equals(cp), "empty collision chunk position");
                check((first == prior.getChunkForCollisions(cp.x, cp.z)) == patched, "unexpected reuse");
                check(prior.getFluidState(pos).isEmpty() && prior.getBlockEntity(pos) == null, "empty reads");
            }
            level.getChunkAt(origin);
            level.setBlockAndUpdate(origin, Blocks.GOLD_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(origin.east(), Blocks.WATER.defaultBlockState());
            level.setBlockAndUpdate(origin.south(), Blocks.CHEST.defaultBlockState());
            var fresh = new PathNavigationRegion(level, origin, points[3]);
            check(prior.getBlockState(origin).is(Blocks.VOID_AIR) && fresh.getBlockState(origin).is(Blocks.GOLD_BLOCK), "snapshot lifetime");
            check(fresh.getFluidState(origin.east()).isSource()
                && fresh.getBlockEntity(origin.south()) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity,
                "real fluid and block entity");
            var nether = server.getLevel(net.minecraft.world.level.Level.NETHER);
            var remote = new PathNavigationRegion(nether, origin, origin);
            check(remote.getChunkForCollisions(origin.getX() >> 4, origin.getZ() >> 4) !=
                prior.getChunkForCollisions(origin.getX() >> 4, origin.getZ() >> 4), "shared between worlds");
            // A corridor along the edge of a 16 x 16 snapshot, with an obstacle to walk around.
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    level.setBlock(origin.offset(x, 0, z), Blocks.STONE.defaultBlockState(), 2);
                }
            }
            for (int x = 6; x < 10; x++) {
                for (int y = 1; y <= 3; y++) {
                    level.setBlock(origin.offset(x, y, 0), Blocks.STONE.defaultBlockState(), 2);
                }
            }
            Mob skeleton = EntityType.SKELETON.create(level);
            skeleton.setPos(origin.getX() + 1.5, origin.getY() + 1, origin.getZ() + 0.5);
            var goal = Set.of(origin.offset(14, 1, 0));
            var finder = new PathFinder(new WalkNodeEvaluator(), 512);
            benchmark("skeleton_paths", () -> {
                long result = 1;
                for (int i = 0; i < PATHS; i++) {
                    var region = new PathNavigationRegion(level, origin, origin.offset(15, 6, 15));
                    var path = finder.findPath(region, skeleton, goal, 32, 0, 1);
                    check(path != null && path.canReach(), "target unreachable");
                    for (int n = 0; n < path.getNodeCount(); n++) {
                        result = 31 * result + path.getNodePos(n).asLong();
                    }
                }
                return result;
            });
            System.out.println("NAV_PASS");
        } catch (Throwable t) {
            t.printStackTrace();
        } finally {
            server.halt(false);
        }
    }

    private static void benchmark(String name, java.util.function.LongSupplier task) {
        for (int i = 0; i < 4; i++) {
            checksum = task.getAsLong();
        }
        constructed = 0;
        counting = true;
        checksum = task.getAsLong();
        counting = false;
        var ms = new double[9];
        for (int i = 0; i < ms.length; i++) {
            long start = System.nanoTime();
            checksum = task.getAsLong();
            ms[i] = (System.nanoTime() - start) / 1e6;
        }
        Arrays.sort(ms);
        System.out.println("NAV_RESULT " + name + " constructed=" + constructed + " median_ms=" + ms[4]
            + " samples_ms=" + Arrays.toString(ms) + " checksum=" + checksum);
    }
}
