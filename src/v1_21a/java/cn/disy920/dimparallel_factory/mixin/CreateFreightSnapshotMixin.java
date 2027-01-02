package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.freight.BeltSnapshots;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = BeltBlockEntity.class, remap = false)
abstract class CreateFreightSnapshotMixin {
    @Inject(method = "write", at = @At("RETURN"))
    private void dimparallel_factory$writeTransportIds(CompoundTag nbt, HolderLookup.Provider registries,
                                                      boolean clientPacket, CallbackInfo ci) {
        if (!clientPacket) {
            BeltSnapshots.capture((BeltBlockEntity)(Object)this, nbt, false);
        }
    }

    @Inject(method = "read", at = @At("RETURN"))
    private void dimparallel_factory$readTransportIds(CompoundTag nbt, HolderLookup.Provider registries,
                                                     boolean clientPacket, CallbackInfo ci) {
        if (!clientPacket) {
            BeltSnapshots.capture((BeltBlockEntity)(Object)this, nbt, true);
        }
    }
}
