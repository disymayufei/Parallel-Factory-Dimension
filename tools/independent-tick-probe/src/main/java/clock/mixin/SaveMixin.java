package clock.mixin;

import clock.ClockProbe;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import clock.ClockLifecycle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class SaveMixin {
    @Inject(method="startTickingChunk", at=@At("RETURN"))
    private void clock$unpack(LevelChunk chunk, CallbackInfo ci) {
        ClockLifecycle.unpacked((ServerLevel)(Object)this, chunk);
    }

    @Inject(method="save", at=@At("HEAD"))
    private void clock$save(CallbackInfo ci) {
        ClockProbe.saving((ServerLevel)(Object)this);
    }
}
