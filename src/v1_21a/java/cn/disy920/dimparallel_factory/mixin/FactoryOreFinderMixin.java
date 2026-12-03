package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.factory.vein.FactoryVeinAccess;

import com.mojang.datafixers.util.Pair;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="com.tom.createores.util.RandomSpreadGenerator", remap=false)
public abstract class FactoryOreFinderMixin {
    @Inject(method="locate(Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/core/BlockPos;Lnet/minecraft/server/level/ServerLevel;I)Lnet/minecraft/core/BlockPos;",at=@At("HEAD"),cancellable=true)
    private void dimparallel_factory$locateType(ResourceLocation id, BlockPos pos, ServerLevel level, int radius, CallbackInfoReturnable<BlockPos> ci) {
        if (FactoryVeinAccess.managed(level)) {
            var found=FactoryVeinAccess.nearest(level,pos,radius, r->r.id().equals(id));
            ci.setReturnValue(found==null?null:found.getFirst());
        }
    }

    @Inject(method="locate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/server/level/ServerLevel;ILjava/util/function/Predicate;)Lcom/mojang/datafixers/util/Pair;",at=@At("HEAD"),cancellable=true)
    private void dimparallel_factory$locateAny(BlockPos pos, ServerLevel level, int radius, Predicate<RecipeHolder<?>> filter,
            CallbackInfoReturnable<Pair<BlockPos,RecipeHolder<?>>> ci) {
        if (FactoryVeinAccess.managed(level)) {
            ci.setReturnValue(FactoryVeinAccess.nearest(level,pos,radius,filter));
        }
    }
}
