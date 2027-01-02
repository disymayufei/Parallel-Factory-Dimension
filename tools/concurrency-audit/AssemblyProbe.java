package probe;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Deterministic scope check. The callback exercises real entity joins while a real block is moved. */
@EventBusSubscriber(modid = "flush_probe")
public final class AssemblyProbe {
    private static int tick;

    private static boolean drop(ServerLevel level) {
        var item = new ItemEntity(level, 4, 67, 4, new ItemStack(Items.STICK));
        boolean accepted = level.addFreshEntity(item);
        item.discard();
        return accepted;
    }

    @SubscribeEvent
    public static void pre(ServerTickEvent.Pre event) {
        if (++tick != 51 || !ModList.get().isLoaded("c6c")) {
            return;
        }
        var levels = new java.util.ArrayList<ServerLevel>();
        for (var level : event.getServer().getAllLevels()) {
            if (level.dimension().location().getPath().startsWith("factory/")) {
                levels.add(level);
            }
        }
        var from = levels.get(0);
        var other = levels.get(1);
        var pos = new BlockPos(6, 70, 6);
        from.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        boolean before = drop(from) && drop(other);
        var transform = new AssemblyTransform(pos, pos.east(), 0, Rotation.NONE, from);
        boolean[] checked = new boolean[3];
        SubLevelAssemblyHelper.moveBlocks(from, transform, () -> {
            if (!checked[0]) {
                checked[0] = true;
                checked[1] = drop(from);
                checked[2] = drop(other);
            }
            return List.of(pos).iterator();
        });
        boolean after = drop(from) && drop(other);
        boolean moved = from.getBlockState(pos.east()).is(Blocks.STONE);
        boolean pass = before && checked[0] && !checked[1] && checked[2] && moved && after;
        System.out.println("ASSEMBLY_" + (pass ? "PASS" : "FAIL") + " before=" + before + " inside=" + checked[1]
            + " unrelated=" + checked[2] + " moved=" + moved + " after=" + after);
    }
}
