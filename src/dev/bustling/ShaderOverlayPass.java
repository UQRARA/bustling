package dev.bustling;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.lwjgl.opengl.GL11;

/**
 * Routes Bustling's 3D tool overlays, region fills, and floating labels to a post-shader pass
 * whenever an Iris shaderpack is active, preventing shaderpacks that drop basic/translucent-entity
 * GBuffer writes (such as Photon) from hiding region fills and 3D info labels.
 */
public final class ShaderOverlayPass {
    private ShaderOverlayPass() {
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
            DeltaTracker deltaTracker,
            Camera camera,
            Matrix4f frustumMatrix,
            Matrix4f projectionMatrix) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !RenderPolicy.isShaderPackActive() || !RenderPolicy.allowToolRender()) {
            return;
        }
        Matrix4f prevProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting prevSorting = RenderSystem.getVertexSorting();
        Matrix4f proj = projectionMatrix != null ? projectionMatrix : prevProjection;
        Matrix4f modelView = frustumMatrix != null ? frustumMatrix : new Matrix4f();
        Matrix4fStack mvStack = RenderSystem.getModelViewStack();
        mvStack.pushMatrix();
        try {
            mvStack.mul(modelView);
            RenderSystem.applyModelViewMatrix();
            mc.getMainRenderTarget().bindWrite(true);
            RenderSystem.setProjectionMatrix(proj, VertexSorting.DISTANCE_TO_ORIGIN);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

            PoseStack poseStack = new PoseStack();
            Frustum frustum = new Frustum(modelView, proj);
            RenderLevelStageEvent overlayEvent = new RenderLevelStageEvent(
                    RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS,
                    renderer,
                    poseStack,
                    modelView,
                    proj,
                    0,
                    deltaTracker,
                    camera,
                    frustum);
            drawOverlayGroup(overlayEvent);

            RenderLevelStageEvent pasteEvent = new RenderLevelStageEvent(
                    RenderLevelStageEvent.Stage.AFTER_PARTICLES,
                    renderer,
                    poseStack,
                    modelView,
                    proj,
                    0,
                    deltaTracker,
                    camera,
                    frustum);
            PasteEffects.draw(pasteEvent);
            mc.renderBuffers().bufferSource().endBatch();
        } finally {
            mvStack.popMatrix();
            RenderSystem.applyModelViewMatrix();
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
