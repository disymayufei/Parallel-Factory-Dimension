package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.item.NozzleDecorationRing;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.propulsionteam.propulsionsimulated.content.thruster.AbstractThrusterBlockEntity", remap = false)
abstract class PropulsionNozzleMixin implements NozzleDecorationRing.Nozzle {
    @Unique private static final String dimparallel$exhaustKey = "dimparallel_factory:exhaust";
    @Unique private byte dimparallel$exhaust;
    @Shadow protected abstract ParticleOptions createParticleOptions();

    @Override
    public ParticleOptions dimparallel$currentExhaust() {
        return dimparallel$selectExhaust(createParticleOptions());
    }

    @Override
    public void dimparallel$setExhaust(byte mode) {
        dimparallel$exhaust = mode;
    }

    @Override
    public ParticleOptions dimparallel$selectExhaust(ParticleOptions original) {
        return NozzleDecorationRing.select(dimparallel$exhaust, original);
    }

    @Inject(method = "read", at = @At("TAIL"))
    private void dimparallel$readExhaust(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket, CallbackInfo ci) {
        dimparallel$exhaust = tag.getByte(dimparallel$exhaustKey);
    }

    @Inject(method = "write", at = @At("TAIL"))
    private void dimparallel$writeExhaust(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket, CallbackInfo ci) {
        if (dimparallel$exhaust != 0) {
            tag.putByte(dimparallel$exhaustKey, dimparallel$exhaust);
        }
    }
}
