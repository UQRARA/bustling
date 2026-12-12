package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/** Uses the current frame's Sable pose while leaving collision and light lookups in plot space. */
final class CrowdRenderSpace {
    private static SablePlots.Frame frame;
    private static Vec3 plotCamera;
    private static final Vector3d OFFSET = new Vector3d();

    private CrowdRenderSpace() {}

    static void select(CrowdData.Emitter row, Vec3 camera) {
        frame = SablePlots.frame(Minecraft.getInstance().level, row, true);
        plotCamera = frame == null ? null : frame.toPlot(camera);
    }

    static Vec3 camera(Vec3 worldCamera) { return plotCamera == null ? worldCamera : plotCamera; }

    static void translate(PoseStack pose, double x, double y, double z) {
        translate(pose, x, y, z, frame);
    }

    static void translate(PoseStack pose, double x, double y, double z, SablePlots.Frame space) {
        if (space == null) {
            pose.translate(x, y, z);
            return;
        }
        space.rotation().transform(OFFSET.set(x, y, z).mul(space.scale()));
        pose.translate(OFFSET.x, OFFSET.y, OFFSET.z);
        rotateAndScale(pose, space);
    }

    private static void rotateAndScale(PoseStack pose, SablePlots.Frame space) {
        pose.mulPose(new Quaternionf(space.rotation()));
        pose.scale((float)space.scale().x(), (float)space.scale().y(), (float)space.scale().z());
    }

    static AABB bounds(AABB box) { return bounds(box, frame); }

    static AABB bounds(AABB box, SablePlots.Frame space) {
        return space == null ? box : space.worldBounds(box);
    }

    static void groundShadow(Minecraft mc, PoseStack pose, MultiBufferSource buffers, double x, double y, double z,
                             float size, float partial) {
        if (!WorldSystem.shadows || CrowdRenderRange.distant(x,y,z)) return;
        if (frame == null) {
            RenderPolicy.groundShadow(mc, pose, buffers, x, y, z, size, partial);
            return;
        }
        pose.pushPose();
        try {
            rotateAndScale(pose, frame);
            RenderPolicy.groundShadow(mc, pose, buffers, x, y, z, size, partial);
        } finally {
            pose.popPose();
        }
    }

    static void clear() { frame = null; plotCamera = null; }
}
