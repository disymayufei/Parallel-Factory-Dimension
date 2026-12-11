package probe.controller;

import cn.disy920.dimparallel_factory.core.DimensionTickCoordinator;
import cn.disy920.dimparallel_factory.factory.FactoryRuntime;
import com.simibubi.create.Create;
import com.simibubi.create.content.logistics.box.PackageItem;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlock.PanelSlot;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBlockEntity;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import io.github.nbcss.createfactorycontroller.content.block.FactoryControllerBlockEntity;
import io.github.nbcss.createfactorycontroller.content.component.VirtualComponentPosition;
import io.github.nbcss.createfactorycontroller.content.component.gauge.VirtualGaugeBehaviour;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Unload a factory containing an unrelated stock link while both order endpoints stay loaded. */
final class MissingLinkProbe {
    private static final BlockPos SOURCE = new BlockPos(5, 86, -1);
    private static final BlockPos SPARE = new BlockPos(101, 87, 101);
    private final String mode = System.getProperty("probe.mode");
    private final ControllerProbe fixture;
    private ServerLevel supply;
    private ServerLevel consumer;
    private ServerLevel spareWorld;
    private UUID network;
    private VirtualGaugeBehaviour gauge;
    private FactoryPanelBehaviour stockPanel;
    private int releasedAt;
    private boolean reopenedSupply;
    private boolean sameWorld() {
        return mode.startsWith("controller-link-same-");
    }

    private BlockPos controllerPos() {
        return sameWorld() ? SOURCE.east(5).above() : SOURCE.above();
    }

    MissingLinkProbe(ControllerProbe fixture) {
        this.fixture = fixture;
    }

    private ServerLevel factory(MinecraftServer server, int index) throws java.io.IOException {
        return server.getLevel(ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.parse(FactoryRuntime.require(server).ensureOwned(new UUID(0, index)))));
    }

    private int remaining() {
        return ((ChestBlockEntity)supply.getBlockEntity(SOURCE.south())).countItem(Items.IRON_INGOT);
    }

    private void sample(String stage) {
        var net = Create.LOGISTICS.logisticsNetworks.get(network);
        var missing = new HashSet<>(net.totalLinks);
        missing.removeAll(net.loadedLinks);
        System.out.println("LINK_SAMPLE " + stage + " tick=" + supply.getServer().getTickCount()
            + " parallel=" + DimensionTickCoordinator.isEnabled() + " missing=" + missing
            + " registered=" + net.totalLinks.size() + " loaded=" + net.loadedLinks.size()
            + " spareChunkLoaded=" + spareWorld.hasChunkAt(SPARE)
            + " spareWorldOnline=" + (supply.getServer().getLevel(spareWorld.dimension()) != null)
            + " waiting=" + gauge.waitingForNetwork + " iron=" + remaining()
            + " orders=" + ControllerProbe.dispatches.get() + " promised=" + gauge.promisedCount);
    }

    private void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        int t = server.getTickCount();
        try {
            if (t == 35) {
                supply = factory(server, 1);
                consumer = sameWorld() ? supply : factory(server, 2);
                spareWorld = sameWorld() || mode.endsWith("-two") ? supply : factory(server, 3);
                server.tickRateManager().setTickRate(100);
                network = ((PackagerLinkBlockEntity)supply.getBlockEntity(SOURCE.above())).behaviour.freqId;
                if (mode.endsWith("-reopen")) {
                    var controller = (FactoryControllerBlockEntity)consumer.getBlockEntity(controllerPos());
                    gauge = (VirtualGaugeBehaviour)controller.components.get(new VirtualComponentPosition(1, 0));
                    gauge.count = 2;
                    var source = server.createCommandSourceStack().withLevel(supply);
                    server.getCommands().performPrefixedCommand(source, "setblock 7 86 -1 minecraft:stone");
                    server.getCommands().performPrefixedCommand(source, "setblock 7 87 -1 create:factory_gauge[face=floor]");
                    var board = (FactoryPanelBlockEntity)supply.getBlockEntity(SOURCE.east(2).above());
                    board.addPanel(PanelSlot.TOP_LEFT, network);
                    stockPanel = board.panels.get(PanelSlot.TOP_LEFT);
                    stockPanel.setFilter(new ItemStack(Items.IRON_INGOT));
                    return;
                }
                spareWorld.setChunkForced(6, 6, true);
                spareWorld.getChunkAt(SPARE);
                spareWorld.setBlockAndUpdate(SPARE.below(), Blocks.STONE.defaultBlockState());
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withLevel(spareWorld),
                    "setblock 101 87 101 create:stock_link[face=floor]");
                var spareLink = (PackagerLinkBlockEntity)spareWorld.getBlockEntity(SPARE);
                spareLink.behaviour.freqId = network;
                spareLink.setChanged();
                ((ChestBlockEntity)supply.getBlockEntity(SOURCE.south())).setItem(0, new ItemStack(Items.IRON_INGOT, 8));
            }
            if (mode.endsWith("-reopen")) {
                if (t == 500 || t == 1000) {
                    System.out.println("NATIVE_PANEL waiting=" + stockPanel.waitingForNetwork
                        + " visible=" + stockPanel.getLevelInStorage() + " iron=" + remaining());
                    if (net.neoforged.fml.ModList.get().isLoaded("factory_stock_diagnostic")) {
                        var source = server.createCommandSourceStack().withLevel(supply);
                        server.getCommands().performPrefixedCommand(source, "factorystock 7 87 -1 minecraft:iron_ingot");
                        server.getCommands().performPrefixedCommand(source, "factorystock 5 87 -1 minecraft:iron_ingot");
                    }
                }
                if (t == 500) {
                    sample("before-reload");
                    require(!spareWorld.hasChunkAt(SPARE) && gauge.waitingForNetwork && remaining() == 7
                        && ControllerProbe.dispatches.get() == 0, "unloaded link must be the only missing endpoint");
                    spareWorld.setChunkForced(6, 6, true);
                }
                if (t == 1000) {
                    sample("after-reload");
                    require(!gauge.waitingForNetwork && remaining() == 6 && ControllerProbe.dispatches.get() == 1, "order resumes");
                    System.out.println("ORDER_PASS " + mode);
                    server.halt(false);
                }
                return;
            }
            if (t == 65) {
                gauge = fixture.setup(consumer, network, Items.DIAMOND, false, controllerPos());
            }
            if (t == 240) {
                sample("before");
                var net = Create.LOGISTICS.logisticsNetworks.get(network);
                var spare = GlobalPos.of(spareWorld.dimension(), SPARE);
                require(net.totalLinks.contains(spare) && net.loadedLinks.containsAll(net.totalLinks), "initial network membership");
                require(remaining() == 7 && ControllerProbe.dispatches.get() == 1, "first order");
                var packager = ((PackagerLinkBlockEntity)supply.getBlockEntity(SOURCE.above())).getPackager();
                require(PackageItem.isPackage(packager.heldBox)
                    && PackageItem.getContents(packager.heldBox).getStackInSlot(0).is(Items.IRON_INGOT), "first parcel");
                packager.heldBox = ItemStack.EMPTY;
                if (mode.equals("controller-link-same-save")) {
                    spareWorld.setChunkForced(6, 6, false);
                    System.out.println("ORDER_PASS " + mode);
                    server.halt(false);
                } else if (mode.contains("-idle")) {
                    spareWorld.setChunkForced(0, 0, false);
                    spareWorld.setChunkForced(0, -1, false);
                    spareWorld.setChunkForced(6, 6, false);
                } else if (mode.endsWith("-two")) {
                    supply.setChunkForced(6, 6, false);
                    FactoryRuntime.loader(server).requestUnload(supply.dimension(), new UUID(0, 1));
                } else if (!mode.endsWith("-control")) {
                    FactoryRuntime.loader(server).requestUnload(spareWorld.dimension(), new UUID(0, 3));
                }
            }
            if (mode.endsWith("-two") && t > 240 && !reopenedSupply && server.getLevel(supply.dimension()) == null
                    && !FactoryRuntime.loader(server).isClosing(supply.dimension())) {
                supply = FactoryRuntime.loader(server).load(supply.dimension()).orElseThrow();
                spareWorld = supply;
                supply.setChunkForced(0, 0, true);
                supply.setChunkForced(0, -1, true);
                reopenedSupply = true;
            }
            if (t > 260 && releasedAt == 0 && (mode.endsWith("-control") || gauge.waitingForNetwork)) {
                var net = Create.LOGISTICS.logisticsNetworks.get(network);
                if (!net.loadedLinks.contains(GlobalPos.of(supply.dimension(), SOURCE.above()))
                        || (mode.endsWith("-two") && !reopenedSupply)) {
                    return;
                }
                sample("raise-target");
                releasedAt = t;
                gauge.count = 2;
            }
            if (releasedAt > 0 && t == releasedAt + 250) {
                sample("second-request");
                if (mode.endsWith("-control")) {
                    require(!gauge.waitingForNetwork && remaining() == 6, "loaded control");
                    System.out.println("ORDER_PASS " + mode);
                    server.halt(false);
                    return;
                }
                require(remaining() == 7 && ControllerProbe.dispatches.get() == 1, "paused second request");
                consumer.setBlockAndUpdate(controllerPos(), Blocks.AIR.defaultBlockState());
                gauge = fixture.setup(consumer, network, Items.DIAMOND, false, controllerPos());
                gauge.count = 2;
            }
            if (releasedAt > 0 && t == releasedAt + 500) {
                sample("after-rebuild");
                int expectedStock = mode.endsWith("-devices") ? 6 : 7;
                require(gauge.waitingForNetwork && remaining() == expectedStock && ControllerProbe.dispatches.get() == 1, "rebuilt controller");
                spareWorld = FactoryRuntime.loader(server).load(spareWorld.dimension()).orElseThrow();
                spareWorld.setChunkForced(6, 6, true);
            }
            if (releasedAt > 0 && t == releasedAt + 800) {
                sample("reloaded");
                int expectedStock = mode.endsWith("-devices") ? 4 : 6;
                require(!gauge.waitingForNetwork && remaining() == expectedStock && ControllerProbe.dispatches.get() == 2, "recovery");
                System.out.println("ORDER_PASS " + mode);
                server.halt(false);
            }
            if (t == 2400 && releasedAt == 0) {
                sample("timeout");
                throw new IllegalStateException("spare did not unload or controller did not wait");
            }
        } catch (Throwable ex) {
            ex.printStackTrace();
            server.halt(false);
        }
    }
}
