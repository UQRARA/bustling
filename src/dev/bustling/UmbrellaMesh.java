package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

final class UmbrellaMesh {
    private static final RenderType CLOTH = RenderType.entityCutoutNoCull(
            ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png"));
    private static final int PANELS = 8;
    private static final float[] X = new float[PANELS + 1], Z = new float[PANELS + 1];
    static {
        for (int i = 0; i <= PANELS; i++) {
            X[i] = (float)Math.cos(i * 2 * Math.PI / PANELS);
            Z[i] = (float)Math.sin(i * 2 * Math.PI / PANELS);
        }
    }

    static void draw(PoseStack stack, MultiBufferSource buffers, int light, CrowdUmbrellas.State state, float offsetX, float offsetZ) {
        var out = buffers.getBuffer(CLOTH);
        float open = state.blend;
        float top = -.30f - .82f * open;
        float radius = .04f + .72f * open;
        float skirt = top + .28f + .14f * (1 - open);
        int color = state.rgb;
        stack.pushPose();
        stack.translate(offsetX * open, 0, offsetZ * open);
        var canopy = stack.last();
        // Two slopes and a narrow bound hem keep the eight gores readable from above and below.
        for (int i = 0; i < PANELS; i++) {
            int face = (i & 1) == 0 ? color : shade(color, .91f);
            band(out, canopy, light, i, .016f, top, radius * .55f, top + .085f, face);
            band(out, canopy, light, i, radius * .55f, top + .085f, radius, skirt, face);
            band(out, canopy, light, i, radius, skirt, radius, skirt + .025f, shade(face, .74f));
        }
        stack.popPose();
        // The shaft leans from the fist towards the crown. The canopy itself stays level.
        float dx = offsetX * open, dz = offsetZ * open;
        float length = (float)Math.sqrt(dx * dx + top * top + dz * dz);
        stack.pushPose();
        stack.mulPose(new org.joml.Quaternionf().rotationTo(0, -1, 0, dx / length, top / length, dz / length));
        for (int i = 0; i < PANELS; i++) {
            band(out, stack.last(), light, i, .016f, -length - .023f, .016f, .09f, 0x55545a);
        }
        stack.popPose();
    }

    private static int shade(int rgb, float factor) {
        return (int)((rgb >> 16) * factor) << 16 | (int)((rgb >> 8 & 255) * factor) << 8
                | (int)((rgb & 255) * factor);
    }

    private static void band(VertexConsumer out, PoseStack.Pose pose, int light, int i,
                             float r1, float y1, float r2, float y2, int rgb) {
        float nx = (X[i] + X[i + 1]) * .5f * (y2 - y1);
        float nz = (Z[i] + Z[i + 1]) * .5f * (y2 - y1);
        float ny = r1 - r2;
        float inv = 1f / (float)Math.sqrt(nx * nx + ny * ny + nz * nz);
        nx *= inv; ny *= inv; nz *= inv;
        vertex(out, pose, light, X[i] * r1, y1, Z[i] * r1, 0, 0, rgb, nx, ny, nz);
        vertex(out, pose, light, X[i] * r2, y2, Z[i] * r2, 0, 1, rgb, nx, ny, nz);
        vertex(out, pose, light, X[i+1] * r2, y2, Z[i+1] * r2, 1, 1, rgb, nx, ny, nz);
        vertex(out, pose, light, X[i+1] * r1, y1, Z[i+1] * r1, 1, 0, rgb, nx, ny, nz);
    }
    private static void vertex(VertexConsumer out, PoseStack.Pose pose, int light, float x, float y, float z,
                               float u, float v, int color, float nx, float ny, float nz) {
        out.addVertex(pose, x, y, z).setColor(0xff000000 | color).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
