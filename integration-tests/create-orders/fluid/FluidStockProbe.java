package probe.fluid;

import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlock.PanelSlot;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlockEntity;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import com.yision.fluidlogistics.api.factorygauge.FactoryGauges;
import com.yision.fluidlogistics.content.logistics.factoryGauge.FactoryGaugeHostHooks;
import com.yision.fluidlogistics.content.logistics.fluidPackage.FluidProxyRegistry;
import io.github.nbcss.createfactorycontroller.content.block.FactoryControllerBlockEntity;
import io.github.nbcss.createfactorycontroller.content.component.VirtualComponentBehaviour.NbtProfile;
import io.github.nbcss.createfactorycontroller.content.component.VirtualComponentPosition;
import io.github.nbcss.createfactorycontroller.content.component.gauge.CflFluidGaugeBehaviour;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

@Mod("fluidstockprobe")
public final class FluidStockProbe {
    private static final BlockPos POS = new BlockPos(5, 86, 5);
    private CflFluidGaugeBehaviour inside;
    private FactoryPanelBehaviour outside;
    private IFluidHandler tank;

    public FluidStockProbe() {
        if ("controller-fluid-stock".equals(System.getProperty("probe.mode"))) {
            NeoForge.EVENT_BUS.addListener(this::tick);
        }
    }

    private static void place(ServerLevel level, BlockPos at, String state) {
        var server = level.getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withLevel(level),
            "setblock " + at.getX() + " " + at.getY() + " " + at.getZ() + " " + state);
    }

    private void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        int tick = server.getTickCount();
        if (tick == 40) {
            String id;
            try {
                id = FactoryRuntime.require(server).ensureOwned(new UUID(0, 1));
            } catch (java.io.IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
            var level = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id)));
            place(level, POS.south(), "create:fluid_tank");
            place(level, POS, "fluidlogistics:fluid_packager[facing=north]");
            place(level, POS.above(), "create:stock_link[face=floor]");
            tank = level.getCapability(Capabilities.FluidHandler.BLOCK, POS.south(), Direction.NORTH);
            tank.fill(new FluidStack(Fluids.WATER, 4000), IFluidHandler.FluidAction.EXECUTE);
            var network = ((PackagerLinkBlockEntity)level.getBlockEntity(POS.above())).behaviour.freqId;
            var item = BuiltInRegistries.ITEM.get(CflFluidGaugeBehaviour.ITEM_ID);
            var water = new FluidStack(Fluids.WATER, 1000);

            place(level, POS.east(2), "createfactorycontroller:factory_controller");
            var ctrl = (FactoryControllerBlockEntity)level.getBlockEntity(POS.east(2));
            var slot = new VirtualComponentPosition(0, 0);
            var gauge = new CflFluidGaugeBehaviour(ctrl, slot, network, item);
            gauge.filter = gauge.filterResolver().fromFluid(water);
            var nbt = gauge.toNBT(level.registryAccess(), NbtProfile.SERVER);
            nbt.putBoolean("IgnoreData", true);
            inside = CflFluidGaugeBehaviour.fromNBT(ctrl, nbt, level.registryAccess());
            ctrl.components.put(slot, inside);
            ctrl.networks.add(network);
            ctrl.setChanged();

            place(level, POS.east(3), "minecraft:stone");
            place(level, POS.east(3).above(), "create:factory_gauge[face=floor]");
            var board = (FactoryPanelBlockEntity)level.getBlockEntity(POS.east(3).above());
            FactoryGaugeHostHooks.addPanelOfType(board, PanelSlot.TOP_LEFT, network, FactoryGauges.findByItem(item).orElseThrow().id());
            outside = board.panels.get(PanelSlot.TOP_LEFT);
            outside.setFilter(FluidProxyRegistry.createKey(water));
        }
        if (tick == 140 || tick == 240) {
            int expected = tick == 140 ? 4000 : 2500;
            int external = outside.getLevelInStorage();
            System.out.println("WATER_STOCK expected=" + expected + " inside=" + inside.stockLevel + " outside=" + external);
            if (inside.stockLevel != expected || external != expected) {
                throw new AssertionError("inconsistent same-network water count");
            }
            if (tick == 140) {
                tank.drain(1500, IFluidHandler.FluidAction.EXECUTE);
            } else {
                System.out.println("ORDER_PASS controller-fluid-stock");
                server.halt(false);
            }
        }
    }
}
