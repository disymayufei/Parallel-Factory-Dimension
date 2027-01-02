package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.freight.BeltSnapshots;
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = TransportedItemStack.class, remap = false)
abstract class CreateFreightTransportMixin implements BeltSnapshots.Transport {
    @Unique private BeltSnapshots.Stamp dimparallel_factory$snapshot;

    @Override
    public BeltSnapshots.Stamp dimparallel_factory$stamp() {
        return dimparallel_factory$snapshot;
    }

    @Override
    public void dimparallel_factory$stamp(BeltSnapshots.Stamp value) {
        dimparallel_factory$snapshot = value;
    }
}
