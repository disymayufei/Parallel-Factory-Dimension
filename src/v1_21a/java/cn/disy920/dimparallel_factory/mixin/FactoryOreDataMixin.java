package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.vein.FactoryVein;
import cn.disy920.dimparallel_factory.factory.vein.FactoryVeinAccess;

import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="com.tom.createores.OreData", remap=false)
public abstract class FactoryOreDataMixin implements FactoryVeinAccess.ChunkData {
    @Shadow private ResourceLocation recipe;
    @Shadow private long extractedAmount;
    @Unique private FactoryVein dimparallel_factory$kind;
    @Unique private net.minecraft.server.level.ServerLevel dimparallel_factory$level;
    @Unique private int dimparallel_factory$cell;
    @Override
    public void dimparallel_factory$assignVein(net.minecraft.server.level.ServerLevel level,int cell,FactoryVein kind) {
        recipe=kind==null ? null : kind.recipe;
        dimparallel_factory$kind=kind;
        dimparallel_factory$level=level;
        dimparallel_factory$cell=cell;
        if (kind!=null) {
            FactoryVeinAccess.checkLegacy(level,cell,kind,extractedAmount);
        }
    }

    @Inject(method="extract",at=@At("HEAD"))
    private void dimparallel_factory$firstExtraction(int amount,org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (amount>0 && dimparallel_factory$kind!=null) {
            FactoryVeinAccess.noteExtraction(dimparallel_factory$level,dimparallel_factory$cell,dimparallel_factory$kind);
        }
    }

    @Inject(method="getResourcesRemaining",at=@At("HEAD"),cancellable=true)
    private void dimparallel_factory$infinite(CallbackInfoReturnable<Long> ci) {
        if (dimparallel_factory$kind!=null) {
            ci.setReturnValue(0L);
        }
    }
}
