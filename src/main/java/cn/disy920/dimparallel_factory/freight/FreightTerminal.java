package cn.disy920.dimparallel_factory.freight;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNull;

public final class FreightTerminal extends Block implements EntityBlock {
    public final boolean sender;

    public FreightTerminal(boolean sender) {
        super(Properties.of().strength(3.5F).sound(SoundType.COPPER).noOcclusion()
            .pushReaction(PushReaction.BLOCK).lightLevel(s -> s.getValue(BlockStateProperties.LIT) ? 8 : 0));
        this.sender = sender;
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
            .setValue(BlockStateProperties.LIT, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.HORIZONTAL_FACING, BlockStateProperties.LIT);
    }

    @Override
    public @NotNull BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public @NotNull BlockEntity newBlockEntity(@NotNull BlockPos pos, @NotNull BlockState state) {
        return new TerminalEntity(pos, state);
    }

    @Override
    protected @NotNull InteractionResult useWithoutItem(
            @NotNull BlockState state,
            @NotNull Level level,
            @NotNull BlockPos pos,
            Player player,
            @NotNull BlockHitResult hit
    ) {
        if (!player.getMainHandItem().isEmpty() || player.getOffhandItem().getItem() instanceof EntanglementChain) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof TerminalEntity terminal) {
            var network = terminal.network();
            String status = network == null ? FreightNetwork.unavailableReason() : network.status(terminal);
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("dimparallel_factory.freight." + status), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void setPlacedBy(
            Level level,
            @NotNull BlockPos pos,
            @NotNull BlockState state,
            @Nullable LivingEntity placer,
            @NotNull ItemStack stack
    ) {
        if (!level.isClientSide && placer != null && level.getBlockEntity(pos) instanceof TerminalEntity terminal) {
            terminal.place(placer.getUUID());
        }
    }

    @Override
    protected void onRemove(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos, BlockState next, boolean moving) {
        if (!next.is(this) && level.getBlockEntity(pos) instanceof TerminalEntity terminal) {
            terminal.destroyed();
        }
        super.onRemove(state, level, pos, next, moving);
    }

    @Override
    protected void tick(
            BlockState state,
            @NotNull ServerLevel level,
            @NotNull BlockPos pos,
            @NotNull RandomSource random) {
        if (state.getValue(BlockStateProperties.LIT)) {
            level.setBlock(pos, state.setValue(BlockStateProperties.LIT, false), Block.UPDATE_CLIENTS);
        }
    }
}
