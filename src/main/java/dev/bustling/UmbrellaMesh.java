package dev.bustling;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/** Anchor the wooden shaft to the wrist and keep the opened canopy level over the head. */
final class UmbrellaMesh {
    private static final float OPEN_SHAFT_LENGTH = 1.10f;
    static final ResourceLocation CANOPY = RainGearItem.STANDARD_UMBRELLA.objPart("canopy");
    static final ResourceLocation HANDLE = RainGearItem.STANDARD_UMBRELLA.objPart("handle");
    private static final ResourceLocation TEX_WHITE = new ResourceLocation("bustling", "textures/entity/white.png");
    private static final ResourceLocation TEX_CLOTH = new ResourceLocation("minecraft", "textures/block/white_wool.png");
    private static final ResourceLocation TEX_WOOD = new ResourceLocation("minecraft", "textures/block/stripped_spruce_log.png");

    private record Quad(float[] px, float[] py, float[] pz, float[] u, float[] v, float nx, float ny, float nz) {}
    private static final Map<ResourceLocation, List<Quad>> CACHE = new HashMap<>();

    static void clearCache() { CACHE.clear(); }

    static void draw(PoseStack pose, MultiBufferSource buffers, int light, CrowdUmbrellas.State state, float offsetX, float offsetZ) {
        float open = state.blend;
        float length = .30f + (OPEN_SHAFT_LENGTH - .30f) * open;
        float width = .08f + 1.42f * state.canopy;
        float dx = offsetX * open, dz = offsetZ * open;
        if (state.simplified) {
            distant(pose.last(), light, state.rgb, dx, -length, dz, width * .60f);
            return;
        }
        float axisLength = (float) Math.sqrt(dx * dx + length * length + dz * dz);
        pose.pushPose();
        try {
            pose.pushPose();
            try {
                pose.mulPose(new Quaternionf().rotationTo(0, 1, 0, dx / axisLength, -length / axisLength, dz / axisLength));
                pose.scale(OPEN_SHAFT_LENGTH, axisLength, OPEN_SHAFT_LENGTH);
                pose.translate(-.5, 0, -.5);
                renderObj(HANDLE, TEX_WOOD, pose, buffers, light, 0xffffff);
            } finally { pose.popPose(); }

            pose.translate(dx, -length, dz);
            pose.mulPose(new Quaternionf().rotationX((float) Math.PI));
            pose.scale(width, .60f + .50f * state.canopy, width);
            pose.translate(-.5, -1, -.5);
            renderObj(CANOPY, TEX_CLOTH, pose, buffers, light, state.rgb);
        } finally { pose.popPose(); }
    }

    private static MultiBufferSource.BufferSource batch;
    private static final float[] RING = {1, .7071f, 0, -.7071f, -1, -.7071f, 0, .7071f, 1, .7071f, 0};

    static void flush() {
        if (batch != null) batch.endBatch();
    }

    private static void distant(PoseStack.Pose p, int light, int rgb, float x, float y, float z, float radius) {
        if (batch == null) batch = MultiBufferSource.immediate(new BufferBuilder(16384));
        var v = batch.getBuffer(RenderType.entityCutoutNoCull(TEX_WHITE));
        for (int i = 0; i < 8; i++) {
            vertex(v, p, light, rgb, x, y, z);
            vertex(v, p, light, rgb, x + radius * RING[i], y + .25f, z + radius * RING[i + 2]);
            vertex(v, p, light, rgb, x + radius * RING[i + 1], y + .25f, z + radius * RING[i + 3]);
            vertex(v, p, light, rgb, x, y, z);
        }
        for (int axis = 0; axis < 2; axis++) {
            float a = axis == 0 ? .023f : 0, b = axis == 1 ? .023f : 0;
            vertex(v, p, light, 0x865338, -a, 0, -b);
            vertex(v, p, light, 0x865338, a, 0, b);
            vertex(v, p, light, 0x865338, x + a, y, z + b);
            vertex(v, p, light, 0x865338, x - a, y, z - b);
        }
    }

    private static void vertex(VertexConsumer v, PoseStack.Pose p, int light, int rgb, float x, float y, float z) {
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
        v.vertex(p.pose(), x, y, z).color(r, g, b, 255).uv(.5f, .5f)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(p.normal(), 0, -1, 0).endVertex();
    }

    private static void renderObj(ResourceLocation objLoc, ResourceLocation tex, PoseStack pose,
                                  MultiBufferSource buffers, int light, int rgb) {
        List<Quad> quads = CACHE.computeIfAbsent(objLoc, UmbrellaMesh::loadObj);
        if (quads.isEmpty()) return;
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(tex));
        PoseStack.Pose last = pose.last();
        Matrix4f mat = last.pose();
        Matrix3f nmat = last.normal();
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
        for (Quad q : quads) {
            for (int i = 0; i < 4; i++) {
                vc.vertex(mat, q.px[i], q.py[i], q.pz[i])
                        .color(r, g, b, 255)
                        .uv(q.u[i], q.v[i])
                        .overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(light)
                        .normal(nmat, q.nx, q.ny, q.nz)
                        .endVertex();
            }
        }
    }

    private static List<Quad> loadObj(ResourceLocation loc) {
        List<Quad> out = new ArrayList<>();
        try {
            var res = Minecraft.getInstance().getResourceManager().getResource(loc);
            if (res.isEmpty()) return out;
            List<float[]> verts = new ArrayList<>();
            List<float[]> uvs = new ArrayList<>();
            try (var reader = new BufferedReader(new InputStreamReader(res.get().open(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.startsWith("v ")) {
                        String[] p = line.split("\\s+");
                        if (p.length >= 4) verts.add(new float[]{Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3])});
                    } else if (line.startsWith("vt ")) {
                        String[] p = line.split("\\s+");
                        if (p.length >= 3) uvs.add(new float[]{Float.parseFloat(p[1]), 1.0f - Float.parseFloat(p[2])});
                    } else if (line.startsWith("f ")) {
                        String[] p = line.split("\\s+");
                        int n = p.length - 1;
                        if (n < 3) continue;
                        int[] vi = new int[n], ti = new int[n];
                        for (int i = 0; i < n; i++) {
                            String[] idx = p[i + 1].split("/");
                            vi[i] = Integer.parseInt(idx[0]) - 1;
                            ti[i] = idx.length > 1 && !idx[1].isEmpty() ? Integer.parseInt(idx[1]) - 1 : -1;
                        }
                        if (n == 3) {
                            addQuad(out, verts, uvs, vi[0], vi[1], vi[2], vi[2], ti[0], ti[1], ti[2], ti[2]);
                        } else {
                            for (int i = 1; i + 2 < n; i += 2) {
                                addQuad(out, verts, uvs, vi[0], vi[i], vi[i + 1], vi[i + 2], ti[0], ti[i], ti[i + 1], ti[i + 2]);
                            }
                            if ((n % 2) == 1) {
                                addQuad(out, verts, uvs, vi[0], vi[n - 2], vi[n - 1], vi[n - 1], ti[0], ti[n - 2], ti[n - 1], ti[n - 1]);
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static void addQuad(List<Quad> out, List<float[]> verts, List<float[]> uvs,
                                int v0, int v1, int v2, int v3, int t0, int t1, int t2, int t3) {
        if (v0 < 0 || v1 < 0 || v2 < 0 || v3 < 0 || v0 >= verts.size() || v1 >= verts.size() || v2 >= verts.size() || v3 >= verts.size()) return;
        float[] a = verts.get(v0), b = verts.get(v1), c = verts.get(v2), d = verts.get(v3);
        float ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2];
        float vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
        float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len > 1e-6f) { nx /= len; ny /= len; nz /= len; } else { nx = 0; ny = 1; nz = 0; }
        float[] uv0 = t0 >= 0 && t0 < uvs.size() ? uvs.get(t0) : new float[]{0.5f, 0.5f};
        float[] uv1 = t1 >= 0 && t1 < uvs.size() ? uvs.get(t1) : new float[]{0.5f, 0.5f};
        float[] uv2 = t2 >= 0 && t2 < uvs.size() ? uvs.get(t2) : new float[]{0.5f, 0.5f};
        float[] uv3 = t3 >= 0 && t3 < uvs.size() ? uvs.get(t3) : new float[]{0.5f, 0.5f};
        out.add(new Quad(
                new float[]{a[0], b[0], c[0], d[0]},
                new float[]{a[1], b[1], c[1], d[1]},
                new float[]{a[2], b[2], c[2], d[2]},
                new float[]{uv0[0], uv1[0], uv2[0], uv3[0]},
                new float[]{uv0[1], uv1[1], uv2[1], uv3[1]},
                nx, ny, nz));
    }
}
