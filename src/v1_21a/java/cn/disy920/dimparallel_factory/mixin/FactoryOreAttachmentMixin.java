package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.vein.FactoryVein;
import cn.disy920.dimparallel_factory.factory.vein.FactoryVeinAccess;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="com.tom.createores.OreDataAttachment", remap=false)
public abstract class FactoryOreAttachmentMixin {
    @Inject(method="getData", at=@At("RETURN"))
    private static void dimparallel_factory$readPlan(LevelChunk chunk, CallbackInfoReturnable<Object> ci) {
        if (chunk.getLevel() instanceof ServerLevel level && FactoryVeinAccess.managed(level)) {
            var pos=chunk.getPos();
            int cell=FactoryVein.cell(pos.x,pos.z);
            ((FactoryVeinAccess.ChunkData)ci.getReturnValue()).dimparallel_factory$assignVein(level,cell,FactoryVeinAccess.sites(level).get(cell));
        }
    }
}
