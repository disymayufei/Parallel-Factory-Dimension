package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.SynchronizedRandomSource;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.function.BiConsumer;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.RandomSequence;
import net.minecraft.world.RandomSequences;
import org.spongepowered.asm.mixin.Mixin;

/** 所有维度共享原版的具名随机序列注册表。 */
@Mixin(RandomSequences.class)
public abstract class RandomSequencesConcurrencyMixin {
    @WrapMethod(method = "get")
    private RandomSource dimparallel_factory$get(ResourceLocation id, Operation<RandomSource> original) {
        synchronized (this) {
            var source = original.call(id);
            return DimensionTickCoordinator.isEnabled() ? new SynchronizedRandomSource(source, this) : source;
        }
    }

    @WrapMethod(method = "forAllSequences")
    private void dimparallel_factory$forAll(BiConsumer<ResourceLocation, RandomSequence> action, Operation<Void> original) {
        synchronized (this) { original.call(action); }
    }

    @WrapMethod(method = "setSeedDefaults")
    private void dimparallel_factory$setDefaults(int salt, boolean seed, boolean sequenceId, Operation<Void> original) {
        synchronized (this) { original.call(salt, seed, sequenceId); }
    }

    @WrapMethod(method = "clear")
    private int dimparallel_factory$clear(Operation<Integer> original) {
        synchronized (this) { return original.call(); }
    }

    @WrapMethod(method = "reset(Lnet/minecraft/resources/ResourceLocation;)V")
    private void dimparallel_factory$reset(ResourceLocation id, Operation<Void> original) {
        synchronized (this) { original.call(id); }
    }

    @WrapMethod(method = "reset(Lnet/minecraft/resources/ResourceLocation;IZZ)V")
    private void dimparallel_factory$resetSeed(ResourceLocation id, int salt, boolean seed, boolean sequenceId, Operation<Void> original) {
        synchronized (this) { original.call(id, salt, seed, sequenceId); }
    }

    @WrapMethod(method = "save")
    private CompoundTag dimparallel_factory$save(CompoundTag tag, HolderLookup.Provider registries, Operation<CompoundTag> original) {
        synchronized (this) { return original.call(tag, registries); }
    }
}
