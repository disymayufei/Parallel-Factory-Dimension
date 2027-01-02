package cn.disy920.dimparallel_factory.logistics;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandler;

/** Optional Create: Storage 1.3.4 / 1.3.8. NetworkItemHandler indexes the complete getBoxes() list. */
final class FxntOrderInputs {
    private static final String ROOT = "net.fxnt.fxntstorage.";
    private static final String NETWORK = ROOT + "storage_network.StorageNetwork";
    private static final String BOX = ROOT + "simple_storage.SimpleStorageBoxEntity";
    private static final boolean SUPPORTED = net.neoforged.fml.ModList.get().getModContainerById("fxntstorage")
        .map(mod -> Set.of("1.3.4", "1.3.8").contains(mod.getModInfo().getVersion().toString())).orElse(false);

    private FxntOrderInputs() {}

    static boolean recognizes(IItemHandler handler) {
        return SUPPORTED && handler != null && handler.getClass().getName().equals(NETWORK + "$NetworkItemHandler");
    }

    /** An empty result on a recognized handler means unsafe to withdraw, including a stale capability. */
    static List<BlockEntity> capture(ServerLevel level, BlockEntity controller, IItemHandler handler) {
        if (controller == null || controller.isRemoved() || controller.getLevel() != level
                || !controller.getClass().getName().equals(ROOT + "controller.StorageControllerEntity")) {
            return List.of();
        }
        try {
            Object network = controller.getClass().getMethod("getConnectedNetwork").invoke(controller);
            if (network == null || !network.getClass().getName().equals(NETWORK)
                    || network.getClass().getMethod("getItemHandler").invoke(network) != handler
                    || !(network.getClass().getMethod("getBoxes").invoke(network) instanceof List<?> boxes)
                    || boxes.isEmpty() || boxes.size() > 4096
                    || !(network.getClass().getMethod("getComponents").invoke(network) instanceof Set<?> components)
                    || !components.contains(controller.getBlockPos())) {
                return List.of();
            }
            Class<?> entry = boxes.getFirst().getClass();
            if (!entry.getName().equals(NETWORK + "$StorageNetworkItem")) { return List.of(); }
            Field entity = entry.getField("simpleStorageBoxEntity");
            Field location = entry.getField("blockPos");
            Class<?> type = entity.getType();
            if (!type.getName().equals(BOX)) { return List.of(); }
            Method storage = type.getMethod("getItemHandler");
            Method capability = type.getMethod("getCapabilityHandler");
            var result = new ArrayList<BlockEntity>(boxes.size() + 1);
            result.add(controller);
            Set<BlockPos> positions = new HashSet<>();
            int slots = 0;
            for (Object item : boxes) {
                if (item.getClass() != entry || !(entity.get(item) instanceof BlockEntity box) || box.getClass() != type
                        || !(location.get(item) instanceof BlockPos pos) || !pos.equals(box.getBlockPos())
                        || !positions.add(pos) || !components.contains(pos) || box.getLevel() != level || box.isRemoved()
                        || !level.hasChunkAt(pos) || level.getBlockEntity(pos) != box
                        || !storage.invoke(box).getClass().getName().equals(BOX + "$1")
                        || !(capability.invoke(box) instanceof IItemHandler view)) {
                    return List.of();
                }
                // Both stock views mutate the same box-local ItemStackHandler saved under Items.
                String name = view.getClass().getName();
                if (!name.equals(BOX + "$2") && !name.equals(ROOT + "simple_storage.CompactingItemHandler")) {
                    return List.of();
                }
                int size = view.getSlots();
                if (size <= 0 || size > 64) { return List.of(); }
                slots += size;
                result.add(box);
            }
            return slots == handler.getSlots() ? List.copyOf(result) : List.of();
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return List.of();
        }
    }
}
