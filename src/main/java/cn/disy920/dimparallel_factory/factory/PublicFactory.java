package cn.disy920.dimparallel_factory.factory;

import cn.disy920.dimparallel_factory.factory.permission.FactoryPermissions;
import java.util.Set;
import java.util.UUID;
import net.minecraft.world.level.Level;

/** One server-owned factory. No player's personal factory slot is consumed. */
public final class PublicFactory {
    public static final String ID = "dimparallel_factory:factory/public";
    private static final net.minecraft.resources.ResourceLocation LOCATION = net.minecraft.resources.ResourceLocation.parse(ID);
    public static final UUID OWNER = UUID.nameUUIDFromBytes(ID.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    public static final String NAME = "公共工厂";
    public static final String NO_FORCE = "公共工厂禁止设置常加载区块。";
    public static final String NO_PHYSICS = "公共工厂禁止创建物理结构。";
    private static final Set<String> ENTRY = Set.of("teleport", "move", "cmd_tp");
    private static final Set<String> BUILD = Set.of("place_block", "break_block", "use_block", "use_entity",
        "container", "redstone", "door", "drop_item", "pickup_item", "edit_sign", "piston", "fluid", "dispenser");

    private PublicFactory() {}

    public static boolean blocksPhysics(Level level) {
        return isPublic(level) || FactoryPhysicsPolicy.disabled(level);
    }

    public static String physicsMessage(Level level) {
        return isPublic(level) ? NO_PHYSICS : "工厂维度已禁用物理化。";
    }

    public static boolean isPublic(Level level) {
        return level != null && LOCATION.equals(level.dimension().location());
    }

    public static boolean fixed(String permission) {
        return ENTRY.contains(permission) || "sable_punch".equals(permission) || "sable_gizmo".equals(permission);
    }

    public static boolean defaultRule(UUID owner, String permission) {
        if (OWNER.equals(owner) && (BUILD.contains(permission) || ENTRY.contains(permission))) {
            return true;
        }
        return FactoryPermissions.defaultPublic(permission);
    }

    public static void checkRule(String id, UUID actor, String permission) {
        if (!ID.equals(id)) {
            return;
        }
        if (fixed(permission)) {
            throw new IllegalArgumentException("公共工厂的通行和物理结构限制不可修改。");
        }
        if (("admin".equals(permission) || "all".equals(permission)) && !OWNER.equals(actor)) {
            throw new SecurityException("只有服务器 OP 可以任免公共工厂管理员。");
        }
    }
}
