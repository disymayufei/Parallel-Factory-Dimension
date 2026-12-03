package cn.disy920.dimparallel_factory.client;

import cn.disy920.dimparallel_factory.DimParallelMod;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createmod.ponder.foundation.PonderIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

public final class FreightPonder implements PonderPlugin {
    private static final BlockPos SENDER = new BlockPos(1, 2, 2);
    private static final BlockPos RECEIVER = new BlockPos(5, 2, 2);

    static void register() { PonderIndex.addPlugin(new FreightPonder()); }

    @Override
    public String getModId() { return "dimparallel_factory"; }

    @Override
    public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.forComponents(helper.asLocation("sending_terminal"), helper.asLocation("receiving_terminal"),
                helper.asLocation("dimensional_entanglement_chain"))
            .addStoryBoard("freight_terminals", FreightPonder::link)
            .addStoryBoard("freight_terminals", FreightPonder::transfer);
    }

    private static void platforms(SceneBuilder scene, SceneBuildingUtil util) {
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(0, 1, 1, 6, 1, 2), Direction.DOWN);
        scene.idle(8);
        scene.world().showSection(util.select().position(SENDER), Direction.DOWN);
        scene.idle(8);
        scene.world().showSection(util.select().position(RECEIVER), Direction.DOWN);
        scene.idle(12);
    }

    private static void caption(SceneBuilder scene, BlockPos pos, String text) {
        scene.overlay().showText(85).text(text).pointAt(Vec3.atCenterOf(pos)).placeNearTarget().attachKeyFrame();
        scene.idle(95);
    }

    private static void link(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("link_freight_terminals", "Linking freight terminals");
        scene.configureBasePlate(0, 0, 7);
        var factory = util.select().fromTo(0, 0, 1, 2, 2, 5);
        // 此处只展示平台和终端，传送带留到后续讲解包裹运输时再展示。
        var factoryPad = util.select().fromTo(0, 0, 1, 2, 0, 5);
        var overworldPad = util.select().fromTo(4, 0, 1, 6, 0, 5);
        var senderColumn = util.select().fromTo(SENDER.below(), SENDER);
        var receiverColumn = util.select().fromTo(RECEIVER.below(), RECEIVER);
        scene.world().showSection(factoryPad, Direction.DOWN);
        scene.world().showSection(senderColumn, Direction.DOWN);
        scene.idle(15);
        caption(scene, SENDER, "Place one terminal in your factory. In this example the sender is here, and you have placed the receiver in the Overworld.");
        var chain = DimParallelMod.DIMENSIONAL_ENTANGLEMENT_CHAIN.toStack();
        scene.overlay().showControls(util.vector().topOf(SENDER), Pointing.DOWN, 80).rightClick().withItem(chain);
        scene.overlay().showOutline(PonderPalette.INPUT, SENDER, util.select().position(SENDER), 80);
        caption(scene, SENDER, "Hold the chain, aim at the sending terminal itself, and right-click once without sneaking.");
        caption(scene, SENDER, "When you see “Terminal selected”, this chain remembers the first end. Keep it with you.");
        scene.overlay().showControls(util.vector().topOf(SENDER), Pointing.DOWN, 55).rightClick()
            .withItem(DimParallelMod.SPACETIME_GEAR.toStack());
        caption(scene, SENDER, "Switch to your Spacetime Gear and return to the Overworld. Keep the selected chain in your inventory.");
        scene.world().hideSection(factory, Direction.UP);
        scene.idle(18);
        scene.world().showSection(overworldPad, Direction.DOWN);
        scene.world().showSection(receiverColumn, Direction.DOWN);
        scene.idle(15);
        scene.overlay().showControls(util.vector().topOf(RECEIVER), Pointing.DOWN, 80).rightClick().withItem(chain);
        scene.overlay().showOutline(PonderPalette.OUTPUT, RECEIVER, util.select().position(RECEIVER), 80);
        caption(scene, RECEIVER, "Switch back to the SAME chain. Aim at the receiving terminal itself and right-click once without sneaking.");
        scene.world().showSection(factoryPad, Direction.DOWN);
        scene.world().showSection(senderColumn, Direction.DOWN);
        scene.idle(12);
        scene.overlay().showBigLine(PonderPalette.GREEN, util.vector().topOf(SENDER), util.vector().topOf(RECEIVER), 80);
        scene.effects().indicateSuccess(RECEIVER);
        caption(scene, RECEIVER, "“Terminals linked” confirms the connection. Cargo can now travel from the sender to the receiver.");
        caption(scene, RECEIVER, "You can select the terminals in either order. Binding in someone else's factory requires their permission.");
        scene.markAsFinished();
    }

    private static void transfer(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("transfer_freight", "Sending and receiving cargo");
        platforms(scene, util);
        scene.world().showSection(util.select().fromTo(0, 1, 3, 6, 1, 5), Direction.DOWN);
        scene.idle(8);
        scene.world().showSection(util.select().fromTo(0, 2, 3, 6, 2, 3), Direction.DOWN);
        scene.idle(12);
        caption(scene, SENDER.south(), "Attach an inserting funnel to the sender's front port. Feed it an item stack or one Create package.");
        var parcel = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("create", "cardboard_package_12x12")));
        moveParcel(scene, SENDER, 3.0, 0.7, parcel);
        pulse(scene, SENDER);
        pulse(scene, RECEIVER);
        caption(scene, RECEIVER.south(), "Use an extracting funnel on the receiver's front port to unload onto the outgoing belt.");
        moveParcel(scene, RECEIVER, 0.7, 3.0, parcel);
        scene.overlay().showControls(util.vector().topOf(SENDER), Pointing.DOWN, 50).rightClick();
        caption(scene, SENDER, "Right-click with an empty hand to check the route. If the receiver unloads or cargo is waiting, the sender refuses new input.");
        scene.markAsFinished();
    }

    private static void pulse(SceneBuilder scene, BlockPos pos) {
        scene.world().modifyBlock(pos, state -> state.setValue(BlockStateProperties.LIT, true), false);
        scene.idle(10);
        scene.world().modifyBlock(pos, state -> state.setValue(BlockStateProperties.LIT, false), false);
    }

    private static void moveParcel(SceneBuilder scene, BlockPos terminal, double start, double end, ItemStack stack) {
        Vec3 origin = new Vec3(terminal.getX() + 0.5, terminal.getY() - 0.05, terminal.getZ() + 0.5);
        var item = scene.world().createItemEntity(origin.add(0, 0, start), Vec3.ZERO, stack.copy());
        scene.world().modifyEntity(item, entity -> entity.setNoGravity(true));
        for (int tick = 1; tick <= 32; tick++) {
            double z = origin.z + start + (end - start) * tick / 32;
            scene.world().modifyEntity(item, entity -> entity.setPos(origin.x, origin.y, z));
            scene.idle(1);
        }
        scene.world().modifyEntity(item, Entity::discard);
    }
}
