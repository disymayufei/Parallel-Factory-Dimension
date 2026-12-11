package probe.controller;

import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import io.github.nbcss.createfactorycontroller.content.block.FactoryControllerBlockEntity;
import io.github.nbcss.createfactorycontroller.content.component.VirtualComponentPosition;
import io.github.nbcss.createfactorycontroller.content.component.connection.LogisticsConnection;
import io.github.nbcss.createfactorycontroller.content.component.gauge.VirtualGaugeBehaviour;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod("controllerprobe")
public class ControllerProbe {
    private final BlockPos supplyPos = new BlockPos(5, 86, -1);
    private ServerLevel supply;
    private VirtualGaugeBehaviour output;
    private VirtualGaugeBehaviour competitor;
    private final String mode = System.getProperty("probe.mode", "");
    public static final java.util.concurrent.atomic.AtomicInteger workers = new java.util.concurrent.atomic.AtomicInteger();
    public static final java.util.concurrent.atomic.AtomicInteger serial = new java.util.concurrent.atomic.AtomicInteger();
    public static final java.util.concurrent.atomic.AtomicInteger dispatches = new java.util.concurrent.atomic.AtomicInteger();
    public static final java.util.concurrent.atomic.AtomicInteger workerDispatches = new java.util.concurrent.atomic.AtomicInteger();

    public ControllerProbe() {
        if (mode.startsWith("controller-link-")) {
            NeoForge.EVENT_BUS.addListener(new MissingLinkProbe(this)::tick);
        } else if (mode.startsWith("controller-") && !mode.equals("controller-fluid-stock")) {
            NeoForge.EVENT_BUS.addListener(this::tick);
        }
    }

    private void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        try {
            if (server.getTickCount() == 40) {
                var service = FactoryRuntime.require(server);
                supply = server.getLevel(ResourceKey.create(Registries.DIMENSION,
                    ResourceLocation.parse(service.ensureOwned(new UUID(0, 1)))));
                var level = "controller-main".equals(System.getProperty("probe.mode")) ? server.overworld()
                    : server.getLevel(ResourceKey.create(Registries.DIMENSION,
                        ResourceLocation.parse(service.ensureOwned(new UUID(0, 2)))));
                var pos = supplyPos.above();
                var network = ((PackagerLinkBlockEntity)supply.getBlockEntity(pos)).behaviour.freqId;
                boolean idle = "controller-idle".equals(mode);
                if ("controller-reopen".equals(mode)) {
                    var saved = (FactoryControllerBlockEntity)level.getBlockEntity(pos);
                    output = (VirtualGaugeBehaviour)saved.components.get(new VirtualComponentPosition(1, 0));
                    if (!output.filter.is(Items.DIAMOND) || !"test".equals(output.recipeAddress)
                            || !network.equals(output.networkId)) {
                        throw new IllegalStateException("Saved gauge configuration changed");
                    }
                } else {
                    output = setup(level, network, Items.DIAMOND, idle);
                }
                if ("controller-save".equals(mode)) {
                    System.out.println("ORDER_PASS controller-save");
                    server.halt(false);
                    return;
                }
                if ("controller-race".equals(mode)) {
                    var other = server.getLevel(ResourceKey.create(Registries.DIMENSION,
                        ResourceLocation.parse(service.ensureOwned(new UUID(0, 3)))));
                    competitor = setup(other, network, Items.EMERALD, false);
                }
            }
            if (server.getTickCount() == 240) {
                var packager = ((PackagerLinkBlockEntity)supply.getBlockEntity(supplyPos.above())).getPackager();
                var iron = ((ChestBlockEntity)supply.getBlockEntity(supplyPos.south())).countItem(Items.IRON_INGOT);
                int boxed = 0;
                if (PackageItem.isPackage(packager.heldBox)) {
                    boxed = PackageItem.getContents(packager.heldBox).getStackInSlot(0).getCount();
                }
                boolean idle = "controller-idle".equals(mode);
                int promises = output.promisedCount + (competitor == null ? 0 : competitor.promisedCount);
                boolean thread = "controller-main".equals(mode) ? serial.get() > 0 && workers.get() == 0
                    : workers.get() > 0 && serial.get() == 0;
                System.out.println("CFC_RESULT source=" + iron + " boxed=" + boxed + " promised=" + promises
                    + " workerTicks=" + workers + " mainTicks=" + serial + " orders=" + dispatches
                    + " workerOrders=" + workerDispatches);
                if (thread && workerDispatches.get() == 0 && packager.queuedExitingPackages.isEmpty()
                        && (idle ? iron == 1 && boxed == 0 && promises == 0 && dispatches.get() == 0
                            : iron == 0 && boxed == 1 && promises == 1 && dispatches.get() == 1
                            && PackageItem.getContents(packager.heldBox).getStackInSlot(0).is(Items.IRON_INGOT))) {
                    System.out.println("ORDER_PASS " + System.getProperty("probe.mode"));
                }
                server.halt(false);
            }
        } catch (Exception failure) {
            failure.printStackTrace();
            server.halt(false);
        }
    }
    VirtualGaugeBehaviour setup(ServerLevel level, UUID network, net.minecraft.world.item.Item product, boolean idle) {
        return setup(level, network, product, idle, supplyPos.above());
    }

    VirtualGaugeBehaviour setup(ServerLevel level, UUID network, net.minecraft.world.item.Item product, boolean idle, BlockPos pos) {
        level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack().withLevel(level),
            "setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " createfactorycontroller:factory_controller");
        var controller = (FactoryControllerBlockEntity)level.getBlockEntity(pos);
        var left = new VirtualComponentPosition(0, 0);
        var right = new VirtualComponentPosition(1, 0);
        var gaugeItem = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(ResourceLocation.parse("create:factory_gauge"));
        var input = new VirtualGaugeBehaviour(controller, left, network, gaugeItem);
        var output = new VirtualGaugeBehaviour(controller, right, network, gaugeItem);
        controller.components.put(left, input);
        controller.components.put(right, output);
        controller.networks.add(network);
        input.filter = new ItemStack(Items.IRON_INGOT);
        output.filter = new ItemStack(product);
        output.count = idle ? 0 : 1;
        output.recipeAddress = "test";
        controller.addConnection(LogisticsConnection.TYPE.name(), left, right, 1);
        controller.setChanged();
        return output;
    }
}
