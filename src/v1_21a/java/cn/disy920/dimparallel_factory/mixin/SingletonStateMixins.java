package cn.disy920.dimparallel_factory.mixin;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerPlayer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.injection.Coerce;

@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbquests.quest.ServerQuestFile", remap = false)
abstract class QuestPlayerContextMixin {
    @Unique private final ThreadLocal<Deque<ServerPlayer>> dimparallel_factory$players = ThreadLocal.withInitial(ArrayDeque::new);

    // The original method already pops in finally, including when the callback throws.
    @Redirect(method = {"withPlayerContext", "getCurrentPlayer"}, require = 4, allow = 4,
        at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Ldev/ftb/mods/ftbquests/quest/ServerQuestFile;playerContextStack:Ljava/util/Deque;"))
    private Deque<ServerPlayer> dimparallel_factory$stack(@Coerce Object owner) {
        return dimparallel_factory$players.get();
    }
}

@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbultimine.FTBUltimine", remap = false)
abstract class UltimineCaptureMixin {
    @WrapOperation(method = "serverStarting", require = 1, allow = 1,
        at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
            target = "Ldev/ftb/mods/ftbultimine/FTBUltimine;cachedDataMap:Ljava/util/Map;"))
    private void dimparallel_factory$cache(@Coerce Object owner, Map<?, ?> value, Operation<Void> original) {
        original.call(owner, new ConcurrentHashMap<>(value));
    }
}

@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbultimine.integration.acceldecay.LogBreakTracker", remap = false)
abstract class UltimineLogMixin {}

@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbultimine.CooldownTracker", remap = false)
abstract class UltimineCooldownMixin {}

@Pseudo
@Mixin(targets = "com.lothrazar.simpletomb.data.DeathHelper", remap = false)
abstract class SimpleTombGravesMixin {}

@Pseudo
@Mixin(targets = "net.olafski.fastleafdecay.FldScheduler", remap = false)
abstract class LeafDecayQueueMixin {}

@Pseudo
@Mixin(targets = "com.mrcrayfish.framework.entity.sync.SyncedEntityData", remap = false)
abstract class FrameworkEntityQueueMixin {}
