package probe;

import cn.disy920.dimparallel_factory.core.SableStepChanges;
import dev.ryanhcode.sable.api.block.BlockWithSubLevelCollisionCallback;
import dev.ryanhcode.sable.api.physics.callback.BlockSubLevelCollisionCallback;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.fml.ModList;

/** Exercise Sable's actual JNI-facing Java dispatch, with no native lock held during negative tests. */
final class AddonProbe {
    private static final BlockPos ABSENT = new BlockPos(32100, 100, 32000);
    private static final BlockPos POS = new BlockPos(10, 110, 10);
    private static final BlockPos FLOOR = new BlockPos(7, 74, 7);

    static void check(ServerLevel level) throws Exception {
        if (!ModList.get().isLoaded("escalated") && !ModList.get().isLoaded("createbigcannons")) {
            return;
        }
        var previous = SubLevelPhysicsSystem.currentlySteppingSystem;
        try {
            SubLevelPhysicsSystem.currentlySteppingSystem = SubLevelPhysicsSystem.require(level);
            if (ModList.get().isLoaded("escalated")) {
                checkMissing(level, callback("escalated:metal_narrow_walkway"));
                System.out.println("WALKWAY_PASS");
            }
            if (ModList.get().isLoaded("createbigcannons")) {
                var shell = callback("createbigcannons:he_shell");
                checkMissing(level, shell);
                checkShell(level, shell);
                System.out.println("SHELL_PASS");
            }
        } finally {
            SubLevelPhysicsSystem.currentlySteppingSystem = previous;
        }
    }

    private static BlockSubLevelCollisionCallback callback(String name) {
        var state = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(name)).defaultBlockState();
        var callback = BlockWithSubLevelCollisionCallback.sable$getCallback(state);
        if (callback == null) {
            throw new AssertionError("Missing Sable callback for " + name);
        }
        return callback;
    }

    private static boolean hit(BlockSubLevelCollisionCallback callback, BlockPos pos) {
        return callback.onCollision(pos.getX(), pos.getY(), pos.getZ(), 0, 0, 0, 1, 0, 0, 50, false)[3] != 0;
    }

    private static void checkMissing(ServerLevel level, BlockSubLevelCollisionCallback callback) {
        if (level.hasChunkAt(ABSENT)) {
            throw new AssertionError("Expected absent chunk");
        }
        SableStepChanges.step(level, () -> {
            if (hit(callback, ABSENT) || level.hasChunkAt(ABSENT)) {
                throw new AssertionError("Collision loaded a missing chunk or changed contact: " + callback);
            }
        });
    }

    private static BlockEntity place(ServerLevel level, BlockPos pos, String item) throws Exception {
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("createbigcannons:he_shell"));
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        var entity = level.getBlockEntity(pos);
        var fuze = BuiltInRegistries.ITEM.get(ResourceLocation.parse("createbigcannons:" + item));
        entity.getClass().getMethod("setFuze", ItemStack.class).invoke(entity, new ItemStack(fuze));
        return entity;
    }

    private static void checkShell(ServerLevel level, BlockSubLevelCollisionCallback shell) throws Exception {
        var first = place(level, POS, "impact_fuze");
        var damage = BuiltInRegistries.DATA_COMPONENT_TYPE.get(ResourceLocation.parse("createbigcannons:fuze_damage"));
        var facing = first.getBlockState().getValue(BlockStateProperties.FACING);
        var point = POS.relative(facing).getCenter();
        var getFuze = first.getClass().getMethod("getFuze");
        Runnable contact = () -> {
            if (shell.onCollision(POS.getX(), POS.getY(), POS.getZ(), 0, 0, 0, point.x, point.y, point.z, 50, false)[3] != 0) {
                throw new AssertionError("Impact fuze should not detonate with chance zero");
            }
        };
        SableStepChanges.step(level, () -> {
            CompletableFuture.allOf(CompletableFuture.runAsync(contact), CompletableFuture.runAsync(contact))
                .orTimeout(3, TimeUnit.SECONDS).join();
            try {
                if (((ItemStack)getFuze.invoke(first)).has(damage)) {
                    throw new AssertionError("Native helper wrote the live fuze");
                }
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
        });
        if (!Integer.valueOf(1).equals(((ItemStack)getFuze.invoke(first)).get(damage))) {
            throw new AssertionError("Lost a fuze update");
        }
        place(level, POS, "inertia_fuze");
        SableStepChanges.step(level, () -> {
            if (!hit(shell, POS) || level.getBlockEntity(POS) != first) {
                throw new AssertionError("Unexpected synchronous shell effect or contact response");
            }
        });
        level.setBlockAndUpdate(POS, Blocks.AIR.defaultBlockState());
        var replacement = place(level, POS, "inertia_fuze");
        SableStepChanges.finishWorldEffects(level.getServer());
        if (level.getBlockEntity(POS) != replacement || first == replacement) {
            throw new AssertionError("Stale callback affected a replacement shell");
        }
        SableStepChanges.step(level, () -> {
            hit(shell, POS);
            hit(shell, POS);
        });
        SableStepChanges.finishWorldEffects(level.getServer());
        if (!level.getBlockState(POS).isAir()) {
            throw new AssertionError("Live shell was not processed at the server handoff");
        }
    }

    // The wheel test assembles a real iron body twelve blocks above this position at tick 70.
    static void prepareDrop(ServerLevel level) throws Exception {
        level.setBlockAndUpdate(FLOOR.below(), Blocks.BEDROCK.defaultBlockState());
        place(level, FLOOR, "inertia_fuze");
    }

    static void verifyDrop(ServerLevel level, boolean landed) {
        if (level.getBlockState(FLOOR).isAir() != landed) {
            throw new AssertionError("Unexpected shell state during Rapier drop, landed=" + landed);
        }
        if (landed) {
            System.out.println("SHELL_DROP_PASS");
        }
    }

    static void checkSave(ServerLevel level) {
        var applied = new AtomicInteger();
        SableStepChanges.step(level, () -> SableStepChanges.enqueueWorldEffect(level, applied::incrementAndGet));
        if (!level.getServer().saveEverything(false, true, true) || applied.get() != 1) {
            throw new AssertionError("Save passed a pending Sable effect: " + applied);
        }
        SableStepChanges.finishWorldEffects(level.getServer());
        if (applied.get() != 1) {
            throw new AssertionError("Duplicate Sable effect");
        }
        System.out.println("PHYSICS_SAVE_PASS");
    }
}
