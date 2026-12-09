package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.logistics.DimensionInventoryIdentifier;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.api.packager.InventoryIdentifier;
import com.simibubi.create.foundation.blockEntity.behaviour.inventory.InvManipulationBehaviour;
import net.createmod.catnip.math.BlockFace;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = InvManipulationBehaviour.class, remap = false)
abstract class CreateInventoryIdentityMixin {
    @WrapOperation(method = "getIdentifiedInventory", at = @At(value = "INVOKE",
        target = "Lcom/simibubi/create/api/packager/InventoryIdentifier;get(Lnet/minecraft/world/level/Level;Lnet/createmod/catnip/math/BlockFace;)Lcom/simibubi/create/api/packager/InventoryIdentifier;"))
    private InventoryIdentifier dimparallel_factory$includeDimension(Level level, BlockFace face,
            Operation<InventoryIdentifier> original) {
        var local = original.call(level, face);
        if (local == null || !(level instanceof ServerLevel) || !DimensionTickCoordinator.serverFeaturesEnabled()) {
            return local;
        }
        return new DimensionInventoryIdentifier(level.dimension(), local);
    }
}
