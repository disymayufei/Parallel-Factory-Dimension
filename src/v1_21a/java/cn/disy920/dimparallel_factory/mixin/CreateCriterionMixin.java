package cn.disy920.dimparallel_factory.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.advancements.CriterionTrigger;
import net.minecraft.server.PlayerAdvancements;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** 各模组的触发器跨维度共享，机械手的模拟玩家也会注册监听器。 */
@Pseudo
@Mixin(targets = {
    "com.simibubi.create.foundation.advancement.CriterionTriggerBase",
    "com.hlysine.create_connected.datagen.advancements.CriterionTriggerBase",
    "dev.simulated_team.simulated.data.advancements.SimulatedCriterionTriggerBase"
}, remap = false)
public abstract class CreateCriterionMixin {
    @WrapMethod(method = {"addPlayerListener", "removePlayerListener"})
    private void dimparallel_factory$changeListener(PlayerAdvancements advancements, CriterionTrigger.Listener<?> listener,
                                                     Operation<Void> original) {
        synchronized (this) {
            original.call(advancements, listener);
        }
    }

    @WrapMethod(method = "removePlayerListeners")
    private void dimparallel_factory$clearListeners(PlayerAdvancements advancements, Operation<Void> original) {
        synchronized (this) {
            original.call(advancements);
        }
    }

    // 进度判定和授予可能回调其他触发器，仅在取得当前触发器的监听器快照时持锁。
    @WrapOperation(method = "trigger", at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object dimparallel_factory$snapshotListeners(Map<?, ?> listeners, Object player, Operation<Object> original) {
        synchronized (this) {
            var current = (Set<?>) original.call(listeners, player);
            return current == null ? null : new LinkedHashSet<>(current);
        }
    }
}
