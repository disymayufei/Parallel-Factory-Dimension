package cn.disy920.dimparallel_factory.client;

import cn.disy920.dimparallel_factory.config.DimParallelConfig;
import java.io.IOException;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLPaths;

final class SingleplayerSettingsScreen extends Screen {
    private final Screen parent;
    private boolean saveFailed;

    SingleplayerSettingsScreen(Screen parent) {
        super(Component.literal("Parallel Factory Dimension 设置"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int x = width / 2 - 110;
        addRenderableWidget(new MechanicalButton(Button.builder(label(), button -> {
            try {
                DimParallelConfig.saveSingleplayerSetting(FMLPaths.CONFIGDIR.get(), !DimParallelConfig.enabledInSingleplayer);
                button.setMessage(label());
                ((MechanicalButton)button).selected(DimParallelConfig.enabledInSingleplayer);
                saveFailed = false;
            } catch (IOException | IllegalArgumentException error) {
                com.mojang.logging.LogUtils.getLogger().error("Could not save singleplayer setting", error);
                saveFailed = true;
            }
        }).bounds(x, height / 2 - 22, 220, 20)).selected(DimParallelConfig.enabledInSingleplayer));
        addRenderableWidget(new MechanicalButton(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
            .bounds(x, height / 2 + 42, 220, 20)));
    }

    private Component label() {
        return Component.literal("单人世界模组功能：" + (DimParallelConfig.enabledInSingleplayer ? "开启" : "关闭"));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, height / 2 - 48, 0xffffff);
        graphics.drawCenteredString(font, "控制工厂维度和维度并行，含局域网世界。", width / 2, height / 2 + 6, 0xc9c6d6);
        graphics.drawCenteredString(font, saveFailed ? "保存失败，请检查配置文件。" : "下次打开单人世界时生效。", width / 2,
            height / 2 + 20, saveFailed ? 0xff8888 : 0xc9c6d6);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
