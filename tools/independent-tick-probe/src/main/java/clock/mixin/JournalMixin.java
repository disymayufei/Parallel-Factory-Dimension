package clock.mixin;

import clock.CreatePulse;
import cn.disy920.dimparallel_factory.freight.CreateOrderJournal;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = CreateOrderJournal.class, remap = false)
abstract class JournalMixin {
    @Inject(method = "transition", at = @At("RETURN"))
    private void clock$written(UUID id, String next, String detail, CompoundTag counts, CallbackInfo ci) {
        CreatePulse.persisted(next);
    }
}
