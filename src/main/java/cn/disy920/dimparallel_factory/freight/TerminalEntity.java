package cn.disy920.dimparallel_factory.freight;

import cn.disy920.dimparallel_factory.DimParallelMod;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNull;

public final class TerminalEntity extends BlockEntity implements IItemHandler {
    final FreightInbox inbox = new FreightInbox();
    private UUID id = UUID.randomUUID();
    private @Nullable UUID placer;

    public TerminalEntity(BlockPos pos, BlockState state) {
        super(DimParallelMod.TERMINAL_ENTITY.get(), pos, state);
    }

    void place(@NotNull UUID owner) {
        var network = network();
        if (network != null) {
            network.offline(this);
        }
        placer = owner;
        setChanged();
        if (network != null) {
            network.online(this);
        }
    }
    record End(String dimension, long pos, UUID id, boolean sender, @Nullable UUID placer) {
        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("dimension", dimension);
            tag.putLong("pos", pos);
            tag.putUUID("id", id);
            tag.putBoolean("sender", sender);
            if (placer != null) {
                tag.putUUID("placer", placer);
            }
            return tag;
        }

        static @NotNull End read(CompoundTag tag) {
            return new End(tag.getString("dimension"), tag.getLong("pos"), tag.getUUID("id"),
                tag.getBoolean("sender"), tag.hasUUID("placer") ? tag.getUUID("placer") : null);
        }
    }
    @NotNull End end() {
        return new End(level.dimension().location().toString(), worldPosition.asLong(), id,
            ((FreightTerminal)getBlockState().getBlock()).sender, placer);
    }

    @Nullable FreightNetwork network() {
        return level instanceof ServerLevel world ? FreightNetwork.get(world.getServer()) : null;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        var network = network();
        if (network != null) {
            network.online(this);
        }
    }

    @Override
    public void setRemoved() {
        var network = network();
        if (network != null) {
            network.offline(this);
        }
        super.setRemoved();
    }

    @Override
    public void onChunkUnloaded() {
        var network = network();
        if (network != null) {
            network.offline(this);
        }
        super.onChunkUnloaded();
    }

    void destroyed() {
        var network = network();
        if (network != null) {
            network.destroyed(this);
        }
    }

    @Override
    protected void saveAdditional(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        inbox.save(tag);
        tag.putUUID("terminal", id);
        if (placer != null) {
            tag.putUUID("placer", placer);
        }
    }

    @Override
    protected void loadAdditional(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        inbox.load(tag);
        if (tag.hasUUID("terminal")) {
            id = tag.getUUID("terminal");
        }
        placer = tag.hasUUID("placer") ? tag.getUUID("placer") : null;
    }

    @Override
    public int getSlots() { return 1; }

    @Override
    public int getSlotLimit(int slot) { return slot == 0 ? Item.ABSOLUTE_MAX_STACK_SIZE : 0; }

    @Override
    public boolean isItemValid(int slot, @NotNull ItemStack stack) {
        return slot == 0 && ((FreightTerminal)getBlockState().getBlock()).sender && !stack.isEmpty();
    }

    @Override
    public @NotNull ItemStack insertItem(int slot, @NotNull ItemStack stack, boolean simulate) {
        var network = network();
        return isItemValid(slot, stack) && network != null ? network.insert(this, stack, simulate) : stack;
    }

    @Override
    public @NotNull ItemStack getStackInSlot(int slot) { return extractItem(slot, Integer.MAX_VALUE, true); }

    @Override
    public @NotNull ItemStack extractItem(int slot, int count, boolean simulate) {
        var network = network();
        return slot == 0 && count > 0 && network != null ? network.extract(this, count, simulate) : ItemStack.EMPTY;
    }
}
