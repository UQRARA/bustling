package dev.bustling;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.network.chat.Component;
import net.minecraft.util.profiling.ProfilerFiller;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/**
 * Routes Bustling's 3D tool overlays, region fills, and floating labels to a post-shader pass
 * whenever an Iris shaderpack is active, preventing shaderpacks that drop basic/translucent-entity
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

    static void drawAfterTranslucent(WorldRenderContext context) {
        if (RenderPolicy.isShaderPackActive()) {
            return;
        }
        drawOverlayGroup(context);
    }

    static void drawPasteAfterTranslucent(WorldRenderContext context) {
        if (RenderPolicy.isShaderPackActive()) {
            return;
        }
        PasteEffects.draw(context);
    }

    public static void drawPostShader(
            LevelRenderer renderer,
            PoseStack poseStack,
            float tickDelta,
            long limitTime,
            boolean renderBlockOutline,
            Camera camera,
            GameRenderer gameRenderer,
            LightTexture lightTexture,
            Matrix4f projectionMatrix) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !RenderPolicy.isShaderPackActive() || !RenderPolicy.allowToolRender()) {
            return;
        }
        Matrix4f prevProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting prevSorting = RenderSystem.getVertexSorting();
        try {
            mc.getMainRenderTarget().bindWrite(true);
            if (projectionMatrix != null) {
                RenderSystem.setProjectionMatrix(projectionMatrix, VertexSorting.DISTANCE_TO_ORIGIN);
            }
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

            PostShaderContext context = new PostShaderContext(
                    renderer,
                    poseStack,
                    tickDelta,
                    limitTime,
                    renderBlockOutline,
                    camera,
                    gameRenderer,
                    lightTexture,
                    projectionMatrix != null ? projectionMatrix : prevProjection,
                    mc.level,
                    mc.getProfiler(),
                    mc.renderBuffers().bufferSource());
            drawOverlayGroup(context);
            PasteEffects.draw(context);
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

    private static void drawOverlayGroup(WorldRenderContext context) {
        SelectionRenderer.onRenderLevel(context);
        DiffuserClient.draw(context);
        SoundDeviceClient.draw(context);
        NodeTool.draw(context);
        OpenBoundaryRenderer.draw(context);
        JurisdictionClient.draw(context);
        DistrictTool.draw(context);
        WandLaser.draw(context);
        CombatTargetRenderer.draw(context);
        CrowdRagdolls.renderBadges(context);
        InfoPointTool.draw(context);
    }

    private static final class PostShaderContext implements WorldRenderContext {
        private final LevelRenderer worldRenderer;
        private final PoseStack matrixStack;
        private final float tickDelta;
        private final long limitTime;
        private final boolean blockOutlines;
        private final Camera camera;
        private final GameRenderer gameRenderer;
        private final LightTexture lightmap;
        private final Matrix4f projectionMatrix;
        private final ClientLevel world;
        private final ProfilerFiller profiler;
        private final MultiBufferSource consumers;
        private Frustum frustum;

        private PostShaderContext(
                LevelRenderer worldRenderer,
                PoseStack matrixStack,
                float tickDelta,
                long limitTime,
                boolean blockOutlines,
                Camera camera,
                GameRenderer gameRenderer,
                LightTexture lightmap,
                Matrix4f projectionMatrix,
                ClientLevel world,
                ProfilerFiller profiler,
                MultiBufferSource consumers) {
            this.worldRenderer = worldRenderer;
            this.matrixStack = matrixStack;
            this.tickDelta = tickDelta;
            this.limitTime = limitTime;
            this.blockOutlines = blockOutlines;
            this.camera = camera;
            this.gameRenderer = gameRenderer;
            this.lightmap = lightmap;
            this.projectionMatrix = projectionMatrix;
            this.world = world;
            this.profiler = profiler;
            this.consumers = consumers;
        }

        @Override
        public LevelRenderer worldRenderer() {
            return this.worldRenderer;
        }

        @Override
        public PoseStack matrixStack() {
            return this.matrixStack;
        }

        @Override
        public float tickDelta() {
            return this.tickDelta;
        }

        @Override
        public long limitTime() {
            return this.limitTime;
        }

        @Override
        public boolean blockOutlines() {
            return this.blockOutlines;
        }

        @Override
        public Camera camera() {
            return this.camera;
        }

        @Override
        public GameRenderer gameRenderer() {
            return this.gameRenderer;
        }

        @Override
        public LightTexture lightmapTextureManager() {
            return this.lightmap;
        }

        @Override
        public Matrix4f projectionMatrix() {
            return this.projectionMatrix;
        }

        @Override
        public ClientLevel world() {
            return this.world;
        }

        @Override
        public ProfilerFiller profiler() {
            return this.profiler;
        }

        @Override
        public boolean advancedTranslucency() {
            return false;
        }

        @Override
        public MultiBufferSource consumers() {
            return this.consumers;
        }

        @Override
        public Frustum frustum() {
            if (this.frustum == null) {
                this.frustum = new Frustum(this.matrixStack.last().pose(), this.projectionMatrix);
            }
            return this.frustum;
        }
    }
}
