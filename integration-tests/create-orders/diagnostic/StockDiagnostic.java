package cn.disy920.factory_stock_diagnostic;

import cn.disy920.dimparallel_factory.core.CreateLogisticsRoutes;
import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import com.mojang.logging.LogUtils;
import com.simibubi.create.Create;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlockEntity;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour;
import com.simibubi.create.content.logistics.packagerLink.LogisticsManager;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import com.simibubi.create.content.logistics.stockTicker.StockCheckingBlockEntity;
import java.util.LinkedHashSet;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@Mod("factory_stock_diagnostic")
public class StockDiagnostic {
    public StockDiagnostic() {
        NeoForge.EVENT_BUS.addListener(this::register);
    }

    private void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("factorystock").requires(src -> src.hasPermission(2))
            .then(Commands.argument("pos", BlockPosArgument.blockPos())
                .then(Commands.argument("item", ItemArgument.item(event.getBuildContext())).executes(ctx ->
                    inspect(ctx.getSource(), BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                        ItemArgument.getItem(ctx, "item").createItemStack(1, false))))));
    }

    private static void report(CommandSourceStack src, String text) {
        LogUtils.getLogger().info("[factory-stock] {}", text);
        src.sendSuccess(() -> Component.literal(text), false);
    }

    private static int inspect(CommandSourceStack src, BlockPos pos, ItemStack item) {
        if (DimensionTickCoordinator.isParallelThread() || !src.getServer().isSameThread()) {
            src.sendFailure(Component.literal("请从管理员聊天栏或服务器控制台运行。"));
            return 0;
        }
        var be = src.getLevel().getBlockEntity(pos);
        if (be instanceof FactoryPanelBlockEntity board) {
            for (var panel : board.panels.values()) {
                if (panel.active) {
                    report(src, "仪表格=" + panel.slot + " 过滤物=" + panel.getFilter() + " 网络=" + panel.network
                        + " 库存=" + panel.getLevelInStorage() + " 已承诺=" + panel.getPromised()
                        + " 等待网络=" + panel.waitingForNetwork + " 库存达标=" + panel.satisfied
                        + " 含在途达标=" + panel.promisedSatisfied + " 红石锁定=" + panel.redstonePowered);
                    if (board.restocker && ItemStack.isSameItemSameComponents(panel.getFilter(), item)) {
                        var receiver = board.getRestockedPackager();
                        if (receiver == null || !receiver.targetInventory.hasInventory()) {
                            report(src, "补货打包机或目标容器不可用");
                        } else {
                            var excluded = receiver.targetInventory.getIdentifiedInventory();
                            int available = LogisticsManager.getStockOf(panel.network, item, excluded);
                            report(src, "补货打包机=" + receiver.getBlockPos().toShortString()
                                + " 排除本仓后可调入=" + available + " 目标容器可识别=" + (excluded != null));
                        }
                    }
                }
            }
            board.panels.values().stream().filter(panel -> panel.active).map(panel -> panel.network)
                .distinct().forEach(id -> missingLinks(src, id));
            return 1;
        }
        LogisticallyLinkedBehaviour device;
        if (be instanceof StockCheckingBlockEntity ticker) {
            device = ticker.behaviour;
        } else if (be instanceof PackagerLinkBlockEntity link) {
            device = link.behaviour;
        } else {
            src.sendFailure(Component.literal("请选择普通工厂仪表、库存终端或打包机上的库存链接。"));
            return 0;
        }
        var id = device.freqId;
        var present = LogisticallyLinkedBehaviour.getAllPresent(id, false);
        var tracked = CreateLogisticsRoutes.LOADED.suppliers(id);
        var saved = Create.LOGISTICS.logisticsNetworks.get(id);
        var positions = new LinkedHashSet<GlobalPos>();
        if (be instanceof PackagerLinkBlockEntity) {
            positions.add(GlobalPos.of(src.getLevel().dimension(), pos));
        }
        for (var link : present) {
            if (link.blockEntity instanceof PackagerLinkBlockEntity) {
                positions.add(GlobalPos.of(link.getWorld().dimension(), link.blockEntity.getBlockPos()));
            }
        }
        for (Object token : tracked) {
            if (token instanceof LogisticallyLinkedBehaviour link) {
                positions.add(GlobalPos.of(link.getWorld().dimension(), link.blockEntity.getBlockPos()));
            }
        }
        if (saved != null) {
            positions.addAll(saved.totalLinks);
        }
        report(src, "网络=" + id + " 查询位置=" + src.getLevel().dimension().location() + " " + pos.toShortString()
            + " 物品=" + item + " 并行=" + DimensionTickCoordinator.isEnabled()
            + " Create可见端点=" + present.size() + " 工厂登记供货端=" + tracked.size()
            + " 存档登记=" + (saved == null ? 0 : saved.totalLinks.size()));
        missingLinks(src, id);
        int recent = be instanceof StockCheckingBlockEntity ticker ? ticker.getRecentSummary().getCountOf(item)
            : LogisticsManager.getSummaryOfNetwork(id, false).getCountOf(item);
        report(src, "普通查询=" + recent + " 精确查询=" + LogisticsManager.getSummaryOfNetwork(id, true).getCountOf(item));
        for (var location : positions.stream().limit(8).toList()) {
            var level = src.getServer().getLevel(location.dimension());
            String where = location.dimension().location() + " " + location.pos().toShortString() + " ";
            if (level == null || !level.hasChunkAt(location.pos())) {
                report(src, where + (level == null ? "维度未加载" : "链接区块未加载"));
                continue;
            }
            if (!(level.getBlockEntity(location.pos()) instanceof PackagerLinkBlockEntity link)) {
                report(src, where + "该位置没有标准库存链接");
                continue;
            }
            var packager = link.getPackager();
            String status = where + " 同频=" + id.equals(link.behaviour.freqId) + " 可见=" + present.contains(link.behaviour)
                + " 红石=" + link.behaviour.redstonePower;
            if (packager == null) {
                report(src, status + " 无可用打包机");
                continue;
            }
            var handler = packager.targetInventory.getInventory();
            int slots = handler == null ? 0 : handler.getSlots();
            long count = 0;
            for (int i = 0; i < Math.min(256, slots); i++) {
                var stack = handler.getStackInSlot(i);
                if (ItemStack.isSameItemSameComponents(stack, item)) {
                    count += stack.getCount();
                }
            }
            report(src, status + " 打包机=" + packager.getBlockPos().toShortString()
                + " 打包机报告=" + packager.getAvailableItems().getCountOf(item)
                + " 待出包记录=" + packager.queuedExitingPackages.size()
                + " 自动补货繁忙=" + packager.isTooBusyFor(LogisticallyLinkedBehaviour.RequestType.RESTOCK)
                + " 容器接口=" + (handler != null) + " 槽位抽查=" + count + "（" + Math.min(256, slots) + "/" + slots + "槽）");
        }
        if (positions.size() > 8) {
            report(src, "仅列前 8 处，可在目标供货链接处再次查询。");
        }
        return 1;
    }

    private static void missingLinks(CommandSourceStack src, java.util.UUID id) {
        var saved = Create.LOGISTICS.logisticsNetworks.get(id);
        if (saved == null) {
            report(src, "找不到网络登记 " + id);
            return;
        }
        var missing = new LinkedHashSet<>(saved.totalLinks);
        missing.removeAll(saved.loadedLinks);
        report(src, "网络=" + id + " 已登记链接中离线=" + missing.size() + "/" + saved.totalLinks.size());
        for (var location : missing.stream().limit(8).toList()) {
            var level = src.getServer().getLevel(location.dimension());
            String status = level == null ? "维度未加载"
                : level.hasChunkAt(location.pos()) ? "区块已加载，链接未报到" : "区块未加载";
            report(src, "离线链接 " + location.dimension().location() + " " + location.pos().toShortString() + " " + status);
        }
    }
}
