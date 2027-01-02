package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.core.LevelBatches;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import java.util.List;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbquests.util.PlayerInventorySummary", remap = false)
abstract class FtbInventoryMixin {
    @ModifyExpressionValue(method = {"build", "getRelevantItems", "lambda$build$1"}, require = 3,
        at = @At(value = "FIELD", target = "Ldev/ftb/mods/ftbquests/util/PlayerInventorySummary;nonEmptyStacks:Ljava/util/List;"))
    private static List<?> dimparallel_factory$items(List<?> original) {
        if (DimensionTickCoordinator.getCurrentDimension() instanceof LevelBatches.Owner owner) {
            return owner.dimparallel_factory$batches().questItems;
        }
        return original;
    }

    @ModifyExpressionValue(method = {"build", "getRelevantItems", "lambda$build$1"}, require = 3,
        at = @At(value = "FIELD", target = "Ldev/ftb/mods/ftbquests/util/PlayerInventorySummary;stacksByItem:Ljava/util/Map;"))
    private static Map<?, ?> dimparallel_factory$byItem(Map<?, ?> original) {
        if (DimensionTickCoordinator.getCurrentDimension() instanceof LevelBatches.Owner owner) {
            return owner.dimparallel_factory$batches().questByItem;
        }
        return original;
    }
}
