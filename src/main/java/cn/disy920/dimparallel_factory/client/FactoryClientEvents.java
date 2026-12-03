package cn.disy920.dimparallel_factory.client;

import cn.disy920.dimparallel_factory.item.BiomassCapsule;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;

@SuppressWarnings("removal")
@EventBusSubscriber(modid = "dimparallel_factory", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class FactoryClientEvents {
    private FactoryClientEvents() {}

    @SubscribeEvent
    public static void setup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        var mods = net.neoforged.fml.ModList.get();
        if (mods.isLoaded("create") && mods.isLoaded("ponder")) {
            event.enqueueWork(FreightPonder::register);
        }
        event.enqueueWork(() -> net.minecraft.client.renderer.item.ItemProperties.register(
            cn.disy920.dimparallel_factory.DimParallelMod.BIOMASS_CAPSULE.get(), ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "filled"),
            (stack, level, entity, seed) -> BiomassCapsule.isFilled(stack) ? 1.0F : 0.0F));
        var container = net.neoforged.fml.ModList.get().getModContainerById("dimparallel_factory").orElseThrow();
        net.neoforged.neoforge.client.gui.IConfigScreenFactory factory =
            (mod, parent) -> new SingleplayerSettingsScreen(parent);
        container.registerExtensionPoint(net.neoforged.neoforge.client.gui.IConfigScreenFactory.class, factory);
    }

    @SubscribeEvent
    public static void registerEffects(RegisterDimensionSpecialEffectsEvent event) {
        event.register(ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "factory"), new FactorySkyEffects());
    }
}
