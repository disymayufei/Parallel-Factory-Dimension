package cn.disy920.dimparallel_factory.mixin;

import cn.disy920.dimparallel_factory.core.SableJournalMoves;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.io.IOException;
import java.nio.file.Path;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Keep BetterTPS's write-through replacement. Never retry the surrounding storage transaction. */
@Pseudo
@Mixin(targets = "com.moepus.sablebettertps.storage.RollbackJournal", remap = false)
abstract class SableBetterTpsJournalMixin {
    @WrapMethod(method = "install(Ljava/nio/file/Path;Ljava/nio/file/Path;)V", require = 1)
    private static void dimparallel_factory$install(Path source, Path target, Operation<Void> original)
            throws IOException {
        SableJournalMoves.install(() -> original.call(source, target));
    }
}
