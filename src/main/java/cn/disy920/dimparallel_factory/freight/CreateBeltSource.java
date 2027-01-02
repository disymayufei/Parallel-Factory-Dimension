package cn.disy920.dimparallel_factory.freight;

import cn.disy920.dimparallel_factory.mixin.CreateFreightBeltAccessor;
import com.simibubi.create.content.kinetics.belt.BeltBlock;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.belt.BeltHelper;
import com.simibubi.create.content.kinetics.belt.BeltPart;
import com.simibubi.create.content.kinetics.belt.BeltSlope;
import com.simibubi.create.content.kinetics.belt.transport.BeltInventory;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import com.simibubi.create.content.logistics.funnel.BeltFunnelBlock;
import com.simibubi.create.content.logistics.funnel.FunnelBlockEntity;
import com.simibubi.create.content.redstone.smartObserver.SmartObserverBlock;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour;
import com.simibubi.create.foundation.item.ItemHelper;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.capabilities.Capabilities;

/** Only full-stack, blocking, unfiltered brass end funnels with a direct terminal handler. */
public final class CreateBeltSource implements FreightBelts.Source {
    public static final FreightBelts.Probe PROBE = CreateBeltSource::inspect;
    private static final ResourceLocation BRASS = ResourceLocation.parse("create:brass_belt_funnel");

    private final ServerLevel level;
    private final TerminalEntity terminal;
    private final BeltInventory inventory;
    private final TransportedItemStack item;
    private final ItemStack original, offered;
    private final BeltBlockEntity controller, segment;
    private final BlockState controllerState, segmentState, funnelState;
    private final FunnelBlockEntity funnel;
    private final InvManipulationBehaviour behaviour;
    private final Direction face;
    private final int offset, length;
    private final float speed;
    private final BeltSnapshots.Stamp stamp;

    private CreateBeltSource(ServerLevel level, TerminalEntity terminal, BeltInventory inventory,
                             TransportedItemStack item, ItemStack offer, BeltBlockEntity controller,
                             BeltBlockEntity segment, FunnelBlockEntity funnel, Direction face) {
        this.level = level;
        this.terminal = terminal;
        this.inventory = inventory;
        this.item = item;
        this.original = item.stack;
        this.offered = offer.copy();
        this.controller = controller;
        this.segment = segment;
        this.funnel = funnel;
        this.behaviour = funnel.getBehaviour(InvManipulationBehaviour.TYPE);
        this.face = face;
        this.offset = segment.index;
        this.length = controller.beltLength;
        this.speed = controller.getSpeed();
        this.controllerState = controller.getBlockState();
        this.segmentState = segment.getBlockState();
        this.funnelState = funnel.getBlockState();
        this.stamp = ((BeltSnapshots.Transport)item).dimparallel_factory$stamp();
    }

    private static FreightBelts.Source inspect(ServerLevel level, Object rawInventory, Object rawItem,
                                               Object behaviour, TerminalEntity terminal, ItemStack offer) {
        if (!(rawInventory instanceof BeltInventory inventory) || !(rawItem instanceof TransportedItemStack item)
                || !ItemStack.matches(offer, item.stack) || !live(level, terminal)) {
            return null;
        }
        var controller = ((CreateFreightBeltAccessor)inventory).dimparallel_factory$controller();
        if (!live(level, controller) || !controller.isController() || controller.isVirtual()
                || !(controller.getBlockState().getBlock() instanceof BeltBlock)
                || controller.getBlockState().getValue(BeltBlock.SLOPE) != BeltSlope.HORIZONTAL) {
            return null;
        }
        var face = terminal.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        var pos = terminal.getBlockPos().relative(face);
        if (!level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof FunnelBlockEntity funnel)
                || !(level.getBlockEntity(pos.below()) instanceof BeltBlockEntity segment)
                || !(segment.getBlockState().getBlock() instanceof BeltBlock)
                || !BRASS.equals(BuiltInRegistries.BLOCK.getKey(funnel.getBlockState().getBlock()))) {
            return null;
        }
        var source = new CreateBeltSource(level, terminal, inventory, item, offer, controller, segment, funnel, face);
        return source.behaviour == behaviour && source.valid() ? source : null;
    }

    private static boolean live(ServerLevel world, BlockEntity block) {
        return block.getLevel() == world && !block.isRemoved() && world.hasChunkAt(block.getBlockPos())
                && world.getBlockEntity(block.getBlockPos()) == block;
    }

    @Override
    public Object identity() {
        return item;
    }

    @Override
    public boolean stamp(CompoundTag tag) {
        if (stamp != null) {
            if (stamp == BeltSnapshots.UNKNOWN || !stamp.controller().equals(controller.getBlockPos())
                    || !BeltDebits.remainingOf(stamp.contents(), tag.getCompound("stack"))) {
                return false;
            }
            BeltDebits.stamp(tag, level.dimension().location().toString(), stamp.controller(), stamp.token(),
                    BeltDebits.count(stamp.contents()), stamp.legacy());
        }
        return true;
    }

    @Override
    public boolean valid() {
        if (!unchanged() || !live(level, terminal) || !live(level, controller) || !live(level, segment)
                || !live(level, funnel) || !controller.isController() || controller.getInventory() != inventory
                || !level.shouldTickBlocksAt(controller.getBlockPos()) || !level.shouldTickBlocksAt(segment.getBlockPos())
                || !level.shouldTickBlocksAt(terminal.getBlockPos())
                || !controller.getBlockPos().equals(segment.getController()) || controller.beltLength != length
                || length < 2 || offset != segment.index || (offset != 0 && offset != length - 1)
                || segmentState.getValue(BeltBlock.PART) != (offset == 0 ? BeltPart.START : BeltPart.END)
                || segmentState.getValue(BeltBlock.SLOPE) != BeltSlope.HORIZONTAL
                || controller.getSpeed() != speed || speed == 0 || controller.getMovementFacing() != face.getOpposite()
                || !BeltHelper.getPositionForOffset(controller, offset).equals(segment.getBlockPos())
                || (offset == 0) != (controller.getDirectionAwareBeltMovementSpeed() < 0)
                || terminal.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING) != face
                || funnelState.getValue(BeltFunnelBlock.HORIZONTAL_FACING) != face
                || funnelState.getValue(BeltFunnelBlock.SHAPE) != BeltFunnelBlock.Shape.RETRACTED
                || funnelState.getValue(BeltFunnelBlock.POWERED)) {
            return false;
        }
        // Observer activation has synchronous neighbour side effects. Leave that path inline.
        for (Direction side : Direction.values()) {
            var adjacent = funnel.getBlockPos().relative(side);
            if (!level.hasChunkAt(adjacent) || level.getBlockState(adjacent).getBlock() instanceof SmartObserverBlock) {
                return false;
            }
        }
        InvManipulationBehaviour inv = funnel.getBehaviour(InvManipulationBehaviour.TYPE);
        FilteringBehaviour filter = funnel.getBehaviour(FilteringBehaviour.TYPE);
        if (inv == null || inv != behaviour || inv.getInventory() != terminal || filter == null || !filter.getFilter().isEmpty()
                || (funnel.getAmountToExtract() != -1 && funnel.getModeToExtract() != ItemHelper.ExtractionCountMode.UPTO)) {
            return false;
        }
        var target = inv.getTarget();
        return target != null && terminal.getBlockPos().equals(target.getConnectedPos())
                && level.getCapability(Capabilities.ItemHandler.BLOCK, terminal.getBlockPos(), face) == terminal;
    }

    @Override
    public boolean unchanged() {
        // getStackAtOffset also excludes Create's queued removals, unlike the raw list.
        return !controller.isRemoved() && !terminal.isRemoved() && !funnel.isRemoved() && !segment.isRemoved()
                && controller.getBlockState() == controllerState && segment.getBlockState() == segmentState
                && funnel.getBlockState() == funnelState && !item.locked && !item.lockedExternally
                && item.beltPosition == offset + 0.5f && inventory.getStackAtOffset(offset) == item
                && item.stack == original && ItemStack.matches(original, offered)
                && ((BeltSnapshots.Transport)item).dimparallel_factory$stamp() == stamp;
    }

    // All actual mutations stay on this level's thread.
    @Override public void withdraw() { item.stack = ItemStack.EMPTY; }
    @Override public void markWithdrawn() { controller.setChanged(); }
    @Override public void undo() { item.stack = original; }

    @Override
    public void notifyTransfer() {
        if (live(level, funnel)) {
            funnel.flap(true);
            funnel.onTransfer(offered);
        }
        if (live(level, controller)) {
            controller.notifyUpdate();
        }
    }
}
