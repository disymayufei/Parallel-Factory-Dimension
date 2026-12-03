package cn.disy920.dimparallel_factory.mixin;

import java.util.UUID;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.jetbrains.annotations.Nullable;

/** 机械动力可选联动：只有存档中确有所有者的机械手才能继承该玩家的权限。 */
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.deployer.DeployerFakePlayer", remap = false)
public interface CreateDeployerOwnerAccessor {
    @Accessor(value = "owner", remap = false)
    @Nullable UUID dimparallel_factory$getDeployerOwner();
}
