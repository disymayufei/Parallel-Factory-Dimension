package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import java.util.ArrayList;
import java.util.List;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Build the playlist privately. Disc lookups can continue streaming the previous complete list. */
@Pseudo
@Mixin(targets = "com.github.tartaricacid.netmusic.config.MusicListManage", remap = false)
abstract class NetMusicSongsMixin {
    private static final String LIST = "Lcom/github/tartaricacid/netmusic/config/MusicListManage;SONGS:Ljava/util/List;";
    @Shadow public static List<?> SONGS;

    // In 1.5.1 the first read is followed by clear(), the second by add() in the track loop.
    @WrapOperation(method = "add163List", require = 2, allow = 2, at = {
        @At(value = "FIELD", target = LIST, opcode = Opcodes.GETSTATIC, ordinal = 0),
        @At(value = "FIELD", target = LIST, opcode = Opcodes.GETSTATIC, ordinal = 1)})
    private static List<?> dimparallel_factory$build(Operation<List<?>> original,
            @Share("songs") LocalRef<List<?>> next) {
        if (next.get() == null) {
            next.set(new ArrayList<>());
        }
        return next.get();
    }

    // The last read passes the completed list to Gson. The plugin marks SONGS volatile.
    @WrapOperation(method = "add163List", require = 1, allow = 1,
        at = @At(value = "FIELD", target = LIST, opcode = Opcodes.GETSTATIC, ordinal = 2))
    private static List<?> dimparallel_factory$publish(Operation<List<?>> original,
            @Share("songs") LocalRef<List<?>> next) {
        List<?> complete = next.get();
        SONGS = complete;
        return complete;
    }
}
