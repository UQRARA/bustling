package dev.bustling;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/**
 * Routes Bustling's 3D tool overlays, region fills, and floating labels to a post-shader pass
 * whenever an Oculus/Iris shaderpack is active, preventing shaderpacks that drop basic/translucent-entity
 * GBuffer writes (such as Photon v1.2a) from hiding region fills and 3D info labels.
 */
public final class ShaderOverlayPass {
    private ShaderOverlayPass() {
    }

    /**
     * Draws 3D world-space label text in MC 1.20.1's billboard coordinate space where {@code scale(-s, -s, +s)}
     * puts {@code +Z} away from the camera. Built-in {@code dropShadow = true} offsets the foreground by
     * {@code +0.03F} (behind the shadow in 1.20.1 3D), so we explicitly draw the shadow at {@code +0.03F}
     * first and the bright foreground at {@code 0.0F} in front of it.
     */
    static void drawLabelText(
            Font font,
            Component text,
            float x,
            float y,
            int color,
            Matrix4f pose,
            MultiBufferSource buffers) {
        int shadowColor = ((color & 0xFCFCFC) >> 2) | (color & 0xFF000000);
        Matrix4f shadowPose = new Matrix4f(pose).translate(0.0F, 0.0F, 0.03F);
        font.drawInBatch(text, x + 1.0F, y + 1.0F, shadowColor, false, shadowPose, buffers,
                Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        font.drawInBatch(text, x, y, color, false, pose, buffers,
                Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
    }

    static void onRenderLevelStage(RenderLevelStageEvent event) {
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            CrowdRagdolls.render(event);
            return;
        }
        if (RenderPolicy.isShaderPackActive()) {
            return;
        }
        if (stage == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            drawOverlayGroup(event);
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            PasteEffects.draw(event);
        }
    }

    public static void drawPostShader(
            LevelRenderer renderer,
            PoseStack poseStack,
            float partialTick,
            Camera camera,
            Matrix4f projectionMatrix) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !RenderPolicy.isShaderPackActive() || !RenderPolicy.allowToolRender()) {
            return;
        }
        Matrix4f prevProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting prevSorting = RenderSystem.getVertexSorting();
        Matrix4f proj = projectionMatrix != null ? projectionMatrix : prevProjection;
        try {
            mc.getMainRenderTarget().bindWrite(true);
            RenderSystem.setProjectionMatrix(proj, VertexSorting.DISTANCE_TO_ORIGIN);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

            Frustum frustum = new Frustum(poseStack.last().pose(), proj);
            RenderLevelStageEvent overlayEvent = new RenderLevelStageEvent(
                    RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS,
                    renderer,
                    poseStack,
                    proj,
                    0,
                    partialTick,
                    camera,
                    frustum);
            drawOverlayGroup(overlayEvent);

            RenderLevelStageEvent pasteEvent = new RenderLevelStageEvent(
                    RenderLevelStageEvent.Stage.AFTER_PARTICLES,
                    renderer,
                    poseStack,
                    proj,
                    0,
                    partialTick,
                    camera,
                    frustum);
            PasteEffects.draw(pasteEvent);
            mc.renderBuffers().bufferSource().endBatch();
        } finally {
            RenderSystem.setProjectionMatrix(prevProjection, prevSorting);
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    private static void drawOverlayGroup(RenderLevelStageEvent event) {
        SelectionRenderer.onRenderLevel(event);
        DiffuserClient.draw(event);
        SoundDeviceClient.draw(event);
        NodeTool.draw(event);
        OpenBoundaryRenderer.draw(event);
        JurisdictionClient.draw(event);
        DistrictTool.draw(event);
        WandLaser.draw(event);
        CombatTargetRenderer.draw(event);
        CrowdRagdolls.render(event);
        InfoPointTool.draw(event);
    }
}
