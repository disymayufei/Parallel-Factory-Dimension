package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.IndependentFactories;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Select the exact tables to wrap at initialization in SharedTablePatches. */
@Pseudo
@Mixin(targets = {
    "com.nobodiiiii.createbiotech.content.slimemimic.SlimeMimicDeathHandler",
    "com.nobodiiiii.createbiotech.content.slimemimic.SlimeMimicCarriedDrops"
}, remap = false)
abstract class SharedBioTechDeathTableMixin {}

@Pseudo
@Mixin(targets = "com.nobodiiiii.createbiotech.content.surgery.SurgicalTableSupportManager", remap = false)
abstract class SharedBioTechSurgeryTableMixin {
    // Unlike the mimic handler, this packet doesn't call ServerLevel.getEntity
    // first. Reclaim the player's level before inspecting a pending release:
    // accepting geometry and the timeout fallback must not both spawn it.
    @Inject(method = "acceptGeometry", at = @At("HEAD"), require = 1)
    private static void dimparallel_factory$ownSurgicalQueue(ServerPlayer player, UUID id, List<?> cubes, CallbackInfo ci) {
        if (player != null && id != null && cubes != null) {
            IndependentFactories.acquire(player.serverLevel());
        }
    }
}
