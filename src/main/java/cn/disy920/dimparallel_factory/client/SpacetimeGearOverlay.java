package cn.disy920.dimparallel_factory.client;

import cn.disy920.dimparallel_factory.DimParallelMod;
import cn.disy920.dimparallel_factory.factory.console.ConsoleRequest;
import cn.disy920.dimparallel_factory.factory.travel.GearTripStatus;
import cn.disy920.dimparallel_factory.factory.travel.SpacetimeGear;

import java.util.UUID;
import net.minecraft.Util;
import net.minecraft.client.multiplayer.ClientLevel;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@EventBusSubscriber(modid = "dimparallel_factory", value = Dist.CLIENT)
public final class SpacetimeGearOverlay {
    private static final ModelResourceLocation CREATE_LARGE = ModelResourceLocation.inventory(ResourceLocation.fromNamespaceAndPath("create", "large_cogwheel"));
    private static final ModelResourceLocation CREATE_SMALL = ModelResourceLocation.inventory(ResourceLocation.fromNamespaceAndPath("create", "cogwheel"));
    private static final ResourceLocation LARGE = ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "textures/gui/gear_12.png");
    private static final ResourceLocation SMALL = ResourceLocation.fromNamespaceAndPath("dimparallel_factory", "textures/gui/gear_8.png");

    private static final float OPACITY = 0.40f;
    private static final float VIEW_ELEVATION = 45.0f;
    private static TextureTarget layer;
    private static UUID activeTrip;
    private static long startedAt;
    private static long lastConsoleRequest;
    private static ClientLevel originLevel;

    public static void status(GearTripStatus status) {
        if (status.phase() == GearTripStatus.Phase.STARTED) {
            activeTrip = status.trip();
            startedAt = Util.getMillis();
            originLevel = Minecraft.getInstance().level;
        } else if (status.trip().equals(activeTrip)) {
            reset();
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { reset(); }

    @SubscribeEvent
    public static void useWhileWaiting(InputEvent.InteractionKeyMappingTriggered event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (event.isAttack() && player != null && player.getMainHandItem().getItem() instanceof SpacetimeGear
                && mc.getConnection() != null && NetworkRegistry.hasChannel(mc.getConnection(), ConsoleRequest.TYPE.id())
                && (mc.getSingleplayerServer() == null || cn.disy920.dimparallel_factory.config.DimParallelConfig.enabledInSingleplayer)) {
            event.setSwingHand(false);
            event.setCanceled(true);
            long now = Util.getMillis();
            if (activeTrip == null && mc.screen == null && now - lastConsoleRequest >= 300) {
                lastConsoleRequest = now;
                FactoryConsoleScreen.request(ConsoleRequest.Action.OPEN, "", "");
            }
            return;
        }
        if (activeTrip != null && event.isUseItem() && player != null && player.getItemInHand(event.getHand()).getItem() instanceof SpacetimeGear) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }

    private static void reset() {
        activeTrip = null;
        originLevel = null;
        if (layer != null) {
            layer.destroyBuffers();
            layer = null;
            Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
        }
    }

    @SubscribeEvent
    public static void render(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        // 物品在游戏 HUD 中使用。重生切换世界前后，两个世界的 Screen 都可能为 null。
        if (mc.screen == null && mc.level != null && (activeTrip == null || mc.level == originLevel)) {
            renderGear(event.getGuiGraphics());
        }
    }

    private static void renderGear(GuiGraphics graphics) {
        var minecraft = Minecraft.getInstance();
        double t;
        if (activeTrip != null) {
            t = (Util.getMillis() - startedAt) / (SpacetimeGear.WINDUP_TICKS * 50.0);
        } else {
            // 旧版服务器只发送原版物品冷却数据。
            if (minecraft.player == null || minecraft.getConnection() == null) {
                return;
            }
            float remaining = minecraft.player.getCooldowns().getCooldownPercent(DimParallelMod.SPACETIME_GEAR.get(),
                minecraft.getTimer().getGameTimeDeltaPartialTick(false));
            if (remaining <= 0) {
                if (layer != null) {
                    reset();
                }
                return;
            }
            if (NetworkRegistry.hasChannel(minecraft.getConnection(), GearTripStatus.TYPE.id())) {
                return;
            }
            t = 1 - remaining;
        }
        float angle = rotation(t);
        var main = minecraft.getMainRenderTarget();
        graphics.flush();
        try {
            if (layer == null) {
                layer = new TextureTarget(main.viewWidth, main.viewHeight, true, Minecraft.ON_OSX);
                layer.setClearColor(0, 0, 0, 0);
            } else if (layer.width != main.viewWidth || layer.height != main.viewHeight) {
                layer.resize(main.viewWidth, main.viewHeight, Minecraft.ON_OSX);
            }
            RenderSystem.depthMask(true);
            layer.clear(Minecraft.ON_OSX);
            layer.bindWrite(true);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            drawPair(graphics, angle);
        } finally {
            main.bindWrite(true);
        }
        composite(graphics);
    }

    static float rotation(double windups) {
        // 沿用原有加速曲线。完成首轮蓄力时，角速度达到每两秒 785 度。
        double angle = windups <= 1 ? 25 * windups + 380 * windups * windups : 405 + 785 * (windups - 1);
        return (float)(angle % 720);
    }

    private static void drawPair(GuiGraphics graphics, float angle) {
        var pose = graphics.pose();
        // 按两个齿轮旋转时扫过的整个范围计算大小，并计入两根齿轮轴的对角偏移。
        float scale = Math.min(graphics.guiWidth() * 0.88f / 2.7f, graphics.guiHeight() * 0.88f / 2.05f);
        // 机械动力的世界内齿轮模型由动力渲染器绘制运动部分。
        // 物品栏模型包含完整齿轮，并会随资源包重新加载。
        var models = Minecraft.getInstance().getModelManager();
        var largeCog = models.getModel(CREATE_LARGE);
        var smallCog = models.getModel(CREATE_SMALL);
        pose.pushPose();
        try {
            pose.translate(graphics.guiWidth() * 0.5f, graphics.guiHeight() * 0.5f, 200);
            if (largeCog != models.getMissingModel() && smallCog != models.getMissingModel()) {
                Lighting.setupFor3DItems();
                pose.scale(scale, scale, scale);
                pose.translate(0.35, -0.25, 0);
                // GUI 的 Y 轴向下。将模型顶部朝观察者方向（+Z）倾斜。
                pose.mulPose(Axis.XP.rotationDegrees(-VIEW_ELEVATION));
                drawCogModel(graphics, largeCog, angle);
                pose.translate(-1, 0, 1);
                drawCogModel(graphics, smallCog, 22.5f - 2 * angle);
                graphics.bufferSource().endBatch(Sheets.cutoutBlockSheet());
            } else {
                float zoom = scale / 35;
                pose.scale(zoom, zoom, 1);
                pose.mulPose(Axis.XP.rotationDegrees(90 - VIEW_ELEVATION));
                drawGear(graphics, LARGE, -16, 0, 54, angle);
                drawGear(graphics, SMALL, 24, 0, 38, 22.5f - 1.5f * angle);
            }
        } finally {
            pose.popPose();
        }
    }

    // 通过深度测试后，将齿轮轮廓一次性合成，使重叠面保持同一透明度。
    private static void composite(GuiGraphics graphics) {
        int w = graphics.guiWidth(), h = graphics.guiHeight();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            RenderSystem.setShaderTexture(0, layer.getColorTextureId());
            RenderSystem.setShaderColor(1, 1, 1, OPACITY);
            var matrix = graphics.pose().last().pose();
            var quad = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            quad.addVertex(matrix, 0, 0, 0).setUv(0, 1);
            quad.addVertex(matrix, 0, h, 0).setUv(0, 0);
            quad.addVertex(matrix, w, h, 0).setUv(1, 0);
            quad.addVertex(matrix, w, 0, 0).setUv(1, 1);
            BufferUploader.drawWithShader(quad.buildOrThrow());
        } finally {
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.disableBlend();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
        }
    }

    private static void drawCogModel(GuiGraphics graphics, BakedModel model, float angle) {
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.scale(1, -1, 1);
            pose.mulPose(Axis.YP.rotationDegrees(angle));
            pose.translate(-0.5, -0.5, -0.5);
            Minecraft.getInstance().getBlockRenderer().getModelRenderer().renderModel(pose.last(),
                graphics.bufferSource().getBuffer(Sheets.cutoutBlockSheet()), null, model, 1, 1, 1,
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
        } finally {
            pose.popPose();
        }
    }

    private static void drawGear(GuiGraphics graphics, ResourceLocation texture, int x, int y, int size, float angle) {
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(angle));
        graphics.blit(texture, -size / 2, -size / 2, 0, 0, size, size, size, size);
        pose.popPose();
    }
}
