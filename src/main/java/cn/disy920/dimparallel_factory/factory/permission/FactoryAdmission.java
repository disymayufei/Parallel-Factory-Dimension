package cn.disy920.dimparallel_factory.factory.permission;

import cn.disy920.dimparallel_factory.factory.FactoryCapacity;
import cn.disy920.dimparallel_factory.factory.FactoryService;

import java.util.UUID;
import java.util.function.BooleanSupplier;

/** 先检查访问权限，再尝试按需加载工厂。 */
public final class FactoryAdmission {
    public enum Result { NOT_FACTORY, ALLOWED, DENIED, FULL }
    private FactoryAdmission() {}

    public static Result check(FactoryService service, String dimension, UUID player,
                               boolean operator, BooleanSupplier ensureLoaded) {
        if (service.ownerOf(dimension).isEmpty()) {
            return Result.NOT_FACTORY;
        }
        if (!mayStay(service, dimension, player, operator)) {
            return Result.DENIED;
        }
        return ensureLoaded.getAsBoolean() ? Result.ALLOWED : Result.FULL;
    }

    public static boolean mayStay(FactoryService service, String dimension, UUID player, boolean operator) {
        return service.permits(true, dimension, player, "teleport", operator)
            && service.permits(true, dimension, player, "move", operator);
    }

    /** 仅控制使用齿轮进入工厂。其他跨维度传送和登录由各自的流程处理。 */
    public static boolean mayUseGear(FactoryService service, String dimension, UUID player, boolean operator) {
        return service.permits(true, dimension, player, "cmd_tp", operator);
    }

    public static boolean isAdmissionPermission(String permission) {
        return "teleport".equals(permission) || "move".equals(permission) || "trusted".equals(permission) || "all".equals(permission);
    }

    public static String message(Result result) {
        return switch (result) {
            case FULL -> FactoryCapacity.FULL_MESSAGE;
            case DENIED -> "你没有进入这个工厂维度的权限。";
            default -> throw new IllegalArgumentException("Admission was not rejected");
        };
    }
}
