package cn.disy920.dimparallel_factory.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** 淡紫色的立方体天空，叠加一层浅淡的原版末地纹理。 */
public final class FactorySkyEffects extends DimensionSpecialEffects {
    private static final ResourceLocation END_SKY = ResourceLocation.withDefaultNamespace("textures/environment/end_sky.png");

    public FactorySkyEffects() { super(Float.NaN, false, SkyType.END, false, false); }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 fog, float sunHeight) {
        return new Vec3(0.69, 0.62, 0.78);
    }

    @Override
    public boolean isFoggyAt(int x, int z) { return false; }

    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partialTick, Matrix4f modelViewMatrix,
                             Camera camera, Matrix4f projectionMatrix, boolean foggy, Runnable setupFog) {
        setupFog.run();
        FogType fluid = camera.getFluidInCamera();
        if (foggy || fluid == FogType.LAVA || fluid == FogType.POWDER_SNOW) {
            return true;
        }
        PoseStack pose = new PoseStack();
        pose.mulPose(modelViewMatrix);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        try {
            for (int i = 0; i < 6; i++) {
                pose.pushPose();
                switch (i) {
                    case 1 -> pose.mulPose(Axis.XP.rotationDegrees(90));
                    case 2 -> pose.mulPose(Axis.XP.rotationDegrees(-90));
                    case 3 -> pose.mulPose(Axis.XP.rotationDegrees(180));
                    case 4 -> pose.mulPose(Axis.ZP.rotationDegrees(90));
                    case 5 -> pose.mulPose(Axis.ZP.rotationDegrees(-90));
                    default -> { }
                }
                Matrix4f matrix = pose.last().pose();
                RenderSystem.setShader(GameRenderer::getPositionColorShader);
                BufferBuilder solid = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
                solid.addVertex(matrix, -100, -100, -100).setColor(194, 177, 215, 255);
                solid.addVertex(matrix, -100, -100, 100).setColor(194, 177, 215, 255);
                solid.addVertex(matrix, 100, -100, 100).setColor(194, 177, 215, 255);
                solid.addVertex(matrix, 100, -100, -100).setColor(194, 177, 215, 255);
                BufferUploader.drawWithShader(solid.buildOrThrow());
                RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
                RenderSystem.setShaderTexture(0, END_SKY);
                BufferBuilder texture = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                texture.addVertex(matrix, -100, -99.99F, -100).setUv(0, 0).setColor(210, 185, 255, 35);
                texture.addVertex(matrix, -100, -99.99F, 100).setUv(0, 16).setColor(210, 185, 255, 35);
                texture.addVertex(matrix, 100, -99.99F, 100).setUv(16, 16).setColor(210, 185, 255, 35);
                texture.addVertex(matrix, 100, -99.99F, -100).setUv(16, 0).setColor(210, 185, 255, 35);
                BufferUploader.drawWithShader(texture.buildOrThrow());
                pose.popPose();
            }
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
        }
        return true;
    }
}
