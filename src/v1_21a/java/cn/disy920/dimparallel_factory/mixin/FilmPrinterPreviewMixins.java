package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.FilmBudgetEncoding;
import cn.disy920.dimparallel_factory.core.FilmBudgetPreview;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.rew1nd.sableschematicapi.survival.filmprinter.FilmPrinterBlockEntity", remap = false)
abstract class FilmPrinterPreviewMixin {
    @Unique private @Nullable FilmBudgetEncoding dimparallel_factory$lastEncoding;

    @WrapMethod(method = "refreshBudget", require = 1)
    private void dimparallel_factory$preview(ServerLevel level, Operation<Void> original) {
        var printer = (BlockEntity) (Object) this;
        FilmBudgetPreview.run(level, printer.getBlockPos(), () -> original.call(level));
    }

    @ModifyExpressionValue(method = "refreshBudget", require = 1, at = @At(value = "INVOKE",
        target = "Ldev/rew1nd/sableschematicapi/survival/filmprinter/BlueprintMaterialQuote;lines()Ljava/util/List;"))
    private List<?> dimparallel_factory$preparePreview(List<?> lines) {
        FilmBudgetPreview.prepare(lines.size());
        return lines;
    }

    // Wrap only the serialization of the finished list. Photomancy rechecks the
    // entire inventory first and still publishes the subject, status and hash.
    @WrapOperation(method = "publishMaterialSnapshot", require = 1, at = @At(value = "INVOKE",
        target = "Ldev/rew1nd/sableschematicapi/survival/filmprinter/FilmPrinterBlockEntity;writeBudget(Ljava/util/List;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/ListTag;"))
    private ListTag dimparallel_factory$encodePreview(List<?> lines, HolderLookup.Provider provider,
            Operation<ListTag> original) {
        var last = dimparallel_factory$lastEncoding;
        boolean preview = FilmBudgetPreview.readBridge((BlockEntity) (Object) this);
        if (preview && last != null) {
            ListTag cached = last.encodedIfUnchanged(provider, lines);
            if (cached != null) {
                return cached;
            }
        }
        dimparallel_factory$lastEncoding = null;
        ListTag encoded = original.call(lines, provider);
        if (preview) {
            dimparallel_factory$lastEncoding = FilmBudgetEncoding.capture(provider, lines, encoded);
        }
        return encoded;
    }

    @Inject(method = "invalidateQuote", at = @At("HEAD"), require = 1)
    private void dimparallel_factory$discardEncoding(CallbackInfo ci) {
        dimparallel_factory$lastEncoding = null;
    }
}

@Pseudo
@Mixin(targets = "dev.rew1nd.sableschematicapi.survival.BudgetLine", remap = false)
abstract class FilmBudgetLineMixin implements FilmBudgetEncoding.Line {
    @Shadow public abstract ItemStack item();
}

@Pseudo
@Mixin(targets = "dev.rew1nd.sableschematicapi.survival.BlueprintCannonMaterialSources$ItemHandlerMaterialSource",
    remap = false)
abstract class FilmItemSourceMixin implements FilmBudgetPreview.Source {
    @Shadow @Final private IItemHandler handler;

    @Override
    public IItemHandler dimparallel_factory$previewHandler() {
        return handler;
    }
}

@Pseudo
@Mixin(targets = "dev.rew1nd.sableschematicapi.survival.BlueprintCannonMaterialBudget", remap = false)
abstract class FilmMaterialBudgetMixin {
    // Only the preview's availability call. Never wrap the source method itself:
    // payment code invokes that same source and must always count live items.
    @WrapOperation(method = "availability", require = 1, at = @At(value = "INVOKE",
        target = "Ldev/rew1nd/sableschematicapi/survival/BlueprintCannonMaterialSource;available(Lnet/minecraft/world/item/ItemStack;)I"))
    private static int dimparallel_factory$countBridge(@Coerce Object source, ItemStack wanted,
            Operation<Integer> original, @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos printer) {
        int count = FilmBudgetPreview.available(level, printer, source, wanted);
        return count >= 0 ? count : original.call(source, wanted);
    }
}
