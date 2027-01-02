package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.AssemblyScope;
import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "org.huahua.pr.Content.Compact.Sable.SableEvents", remap = false)
abstract class C6cDropMixin {
    @ModifyExpressionValue(method = "onEntityJoin", require = 1, at = @At(value = "FIELD", opcode = Opcodes.GETSTATIC,
        target = "Lorg/huahua/pr/Content/Compact/Sable/SableEvents;prevent_item_entity:Z"))
    private static boolean dimparallel_factory$localMove(boolean original, EntityJoinLevelEvent event) {
        return DimensionTickCoordinator.isEnabled() ? AssemblyScope.contains(event.getLevel()) : original;
    }
}
