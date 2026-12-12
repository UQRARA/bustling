package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import org.joml.Quaternionf;

/** Anchor the wooden shaft to the wrist and keep the opened canopy level over the head. */
final class UmbrellaMesh {
    private static final float OPEN_SHAFT_LENGTH = 1.10f;
    static final ModelResourceLocation CANOPY = RainGearItem.STANDARD_UMBRELLA.modelPart("canopy");
    static final ModelResourceLocation HANDLE = RainGearItem.STANDARD_UMBRELLA.modelPart("handle");

    static void draw(PoseStack pose, MultiBufferSource buffers, int light, CrowdUmbrellas.State state, float offsetX, float offsetZ) {
        float open = state.blend;
        float length = .30f + (OPEN_SHAFT_LENGTH - .30f) * open;
        float width = .08f + 1.42f * state.canopy;
        float dx = offsetX * open, dz = offsetZ * open;
        if (state.simplified) {
            distant(pose.last(), light, state.rgb, dx, -length, dz, width * .60f);
            return;
        }
        float axisLength = (float)Math.sqrt(dx * dx + length * length + dz * dz);
        pose.pushPose();
        try {
            pose.pushPose();
            try {
                pose.mulPose(new Quaternionf().rotationTo(0, 1, 0, dx / axisLength, -length / axisLength, dz / axisLength));
                pose.scale(OPEN_SHAFT_LENGTH, axisLength, OPEN_SHAFT_LENGTH);
                pose.translate(-.5, 0, -.5);
                render(HANDLE, pose, buffers, light, 0xffffff);
            } finally { pose.popPose(); }

            pose.translate(dx, -length, dz);
            pose.mulPose(new Quaternionf().rotationX((float)Math.PI));
            pose.scale(width, .60f + .50f * state.canopy, width);
            pose.translate(-.5, -1, -.5);
            render(CANOPY, pose, buffers, light, state.rgb);
        } finally { pose.popPose(); }
    }

    // A single stream for all distant umbrellas. Alternating the player and block atlas
    // in the main buffer would otherwise flush both once per pedestrian.
    private static MultiBufferSource.BufferSource batch;
    private static final float[] RING = {1,.7071f,0,-.7071f,-1,-.7071f,0,.7071f,1,.7071f,0};
    static void flush() {
        if (batch != null) batch.endBatch();
    }

    private static void distant(PoseStack.Pose p, int light, int rgb, float x, float y, float z, float radius) {
        if (batch == null) batch = MultiBufferSource.immediate(new ByteBufferBuilder(16384));
        var v = batch.getBuffer(RenderType.entityCutoutNoCull(ResourceLocation.fromNamespaceAndPath("bustling","textures/entity/white.png")));
        for (int i=0; i<8; i++) {
            vertex(v,p,light,rgb,x,y,z);
            vertex(v,p,light,rgb,x+radius*RING[i],y+.25f,z+radius*RING[i+2]);
            vertex(v,p,light,rgb,x+radius*RING[i+1],y+.25f,z+radius*RING[i+3]);
            vertex(v,p,light,rgb,x,y,z);
        }
        for (int axis=0;axis<2;axis++) {
            float a = axis == 0 ? .023f : 0, b = axis == 1 ? .023f : 0;
            vertex(v,p,light,0x865338,-a,0,-b);
            vertex(v,p,light,0x865338,a,0,b);
            vertex(v,p,light,0x865338,x+a,y,z+b);
            vertex(v,p,light,0x865338,x-a,y,z-b);
        }
    }

    private static void vertex(VertexConsumer v, PoseStack.Pose p, int light, int rgb, float x,float y,float z) {
        v.addVertex(p.pose(),x,y,z).setColor(0xff000000 | rgb).setUv(.5f,.5f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p,0,-1,0);
    }

    private static void render(ModelResourceLocation part, PoseStack pose, MultiBufferSource buffers, int light, int rgb) {
        var mc = Minecraft.getInstance();
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(Sheets.cutoutBlockSheet()),
                null, mc.getModelManager().getModel(part), (rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f,
                (rgb & 255) / 255f, light, OverlayTexture.NO_OVERLAY);
    }
}
