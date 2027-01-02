package cn.disy920.dimparallel_factory.factory.permission;

import cn.disy920.dimparallel_factory.factory.PublicFactory;
import cn.disy920.dimparallel_factory.factory.FactoryRegistry;

import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/** 工厂维度的服务端策略。调用方须先确定实际所属的父维度。 */
public final class FactoryAccess {
    private FactoryAccess() {}

    public static boolean allows(FactoryRegistry registry, boolean factoryDimension, String dimension,
                                 @Nullable UUID actor, String permission, boolean operatorBypass) {
        if (!factoryDimension) {
            return true;
        }
        if (PublicFactory.ID.equals(dimension) && ("sable_gizmo".equals(permission) || "sable_punch".equals(permission))) {
            return false;
        }
        if (operatorBypass) {
            return true;
        }
        if (registry.ownerOf(dimension).isEmpty()) {
            return false;
        }
        if (actor == null) {
            return FactoryPermissions.environmentPermissions().contains(permission)
                && registry.allowsPublic(dimension, permission);
        }
        return FactoryPermissions.playerPermissions().contains(permission)
            && registry.allows(dimension, actor, permission);
    }

    public static boolean allowsFakePlayer(FactoryRegistry registry, boolean factoryDimension, String dimension,
                                           @Nullable UUID actor, String permission) {
        if (!factoryDimension) {
            return true;
        }
        return actor != null && FactoryPermissions.individualPlayerPermissions().contains(permission)
            && registry.allowsFakePlayer(dimension, actor, permission);
    }
}
