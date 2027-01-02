package probe.hooks;

import java.io.IOException;
import java.nio.ByteBuffer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionFile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import probe.FlushProbe;

@Mixin(RegionFile.class)
abstract class WriteDelay {
    @Inject(method = "write", at = @At("HEAD"))
    private void slowWrite(ChunkPos pos, ByteBuffer data, CallbackInfo ci) throws IOException {
        if (FlushProbe.armed && pos.equals(FlushProbe.CHUNK)
                && ((RegionFile)(Object)this).getPath().getParent().endsWith("region")) {
            FlushProbe.delay();
        }
    }
}
