package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.LevelBatches;
import net.minecraft.world.damagesource.DamageSource;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.simibubi.create.content.equipment.extendoGrip.ExtendoGripItem", remap = false)
abstract class CreateExtendoDamageMixin {
    private static final String SOURCE = "Lcom/simibubi/create/content/equipment/extendoGrip/ExtendoGripItem;lastActiveDamageSource:Lnet/minecraft/world/damagesource/DamageSource;";

    @WrapOperation(method = "attacksByExtendoGripHaveMoreKnockback", require = 2,
        at = @At(value = "FIELD", target = SOURCE, opcode = Opcodes.GETSTATIC))
    private static DamageSource dimparallel_factory$source(Operation<DamageSource> original) {
        var batch = LevelBatches.worker();
        return batch == null ? original.call() : batch.attack;
    }

    @WrapOperation(method = {"bufferLivingAttackEvent", "attacksByExtendoGripHaveMoreKnockback"}, require = 2,
        at = @At(value = "FIELD", target = SOURCE, opcode = Opcodes.PUTSTATIC))
    private static void dimparallel_factory$buffer(DamageSource value, Operation<Void> original) {
        var batch = LevelBatches.worker();
        if (batch == null) {
            original.call(value);
        } else {
            batch.attack = value;
        }
    }
}
