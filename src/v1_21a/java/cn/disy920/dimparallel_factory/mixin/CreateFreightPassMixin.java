package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.freight.FreightBelts;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Level.class)
abstract class CreateFreightPassMixin {
    @WrapMethod(method = "tickBlockEntities")
    private void dimparallel_factory$freightPass(Operation<Void> original) {
        if ((Object)this instanceof ServerLevel level) {
            FreightBelts.tick(level, () -> original.call());
        } else {
            original.call();
        }
    }
}
