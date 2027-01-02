package cn.disy920.dimparallel_factory.item;

import cn.disy920.dimparallel_factory.factory.permission.FactoryProtection;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

public final class NozzleDecorationRing extends Item {
    public interface Nozzle {
        ParticleOptions dimparallel$currentExhaust();
        ParticleOptions dimparallel$selectExhaust(ParticleOptions original);
        void dimparallel$setExhaust(byte mode);
    }

    public interface Multiblock {
        @Nullable BlockPos dimparallel$controllerPosition();
    }

    public static final byte NORMAL = 1;
    public static final byte PLASMA = 2;

    private static final class Exhaust {
        static final ParticleOptions NORMAL = read("plume");
        static final ParticleOptions PLASMA = read("plasma");

        private static ParticleOptions read(String name) {
            var type = BuiltInRegistries.PARTICLE_TYPE.getOptional(ResourceLocation.fromNamespaceAndPath("createpropulsion", name)).orElseThrow();
            return type.codec().codec().parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow();
        }
    }

    public static ParticleOptions select(byte mode, ParticleOptions original) {
        return switch (mode) {
            case NORMAL -> Exhaust.NORMAL;
            case PLASMA -> Exhaust.PLASMA;
            default -> original;
        };
    }

    public NozzleDecorationRing() {
        super(new Properties().stacksTo(1));
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        var level = context.getLevel();
        BlockEntity target = level.getBlockEntity(context.getClickedPos());
        if (!(target instanceof Nozzle)) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(context.getPlayer() instanceof ServerPlayer player) || !player.mayBuild()
                || !FactoryProtection.canPlayerPerform(player, "use_block")) {
            return InteractionResult.FAIL;
        }
        if (target instanceof Multiblock part && part.dimparallel$controllerPosition() != null) {
            var controller = part.dimparallel$controllerPosition();
            if (!level.hasChunkAt(controller)) {
                return InteractionResult.FAIL;
            }
            var main = level.getBlockEntity(controller);
            if (main == null || main.getType() != target.getType()) {
                return InteractionResult.FAIL;
            }
            target = main;
        }
        var nozzle = (Nozzle) target;
        var current = nozzle.dimparallel$currentExhaust();
        boolean wasPlasma = current != null && current.getType() == Exhaust.PLASMA.getType();
        nozzle.dimparallel$setExhaust(wasPlasma ? NORMAL : PLASMA);
        target.setChanged();
        level.sendBlockUpdated(target.getBlockPos(), target.getBlockState(), target.getBlockState(), Block.UPDATE_CLIENTS);
        player.displayClientMessage(Component.translatable(wasPlasma ? "dimparallel_factory.nozzle.normal" : "dimparallel_factory.nozzle.plasma"), true);
        return InteractionResult.CONSUME;
    }
}
