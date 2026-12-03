package cn.disy920.dimparallel_factory.factory;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

/** 即使工厂内没有玩家，也要检查存档里是否还有任务需要维度保持加载。 */
final class FactoryUnloadSafety {
    private static final Logger LOGGER = LogUtils.getLogger();
    private FactoryUnloadSafety() {}

    static boolean hasSableTicketsOrUnknown(ServerLevel level) {
        if (!ModList.get().isLoaded("sable")) {
            return false;
        }
        try {
            Class<?> containerClass = Class.forName("dev.ryanhcode.sable.api.sublevel.SubLevelContainer");
            Class<?> serverContainerClass = Class.forName("dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer");
            // 反射调用 getMethod 会枚举同名重载，其中包含仅客户端存在的 ClientLevel。按签名查找方法句柄可避免服务端加载该类。
            var lookup = MethodHandles.publicLookup();
            var getContainer = lookup.findStatic(containerClass, "getContainer",
                MethodType.methodType(serverContainerClass, ServerLevel.class));
            Object container = getContainer.invoke(level);
            if (container == null) {
                return true;
            }
            var getTickets = lookup.findVirtual(serverContainerClass, "getAllTickets", MethodType.methodType(Map.class));
            Object tickets = getTickets.invoke(container);
            return !(tickets instanceof Map<?, ?> map) || !map.isEmpty();
        } catch (Throwable error) {
            if (error instanceof Error fatal && !(fatal instanceof LinkageError)) {
                throw fatal;
            }
            LOGGER.error("Cannot inspect Sable tickets in {}; refusing to unload", level.dimension().location(), error);
            return true;
        }
    }
}
