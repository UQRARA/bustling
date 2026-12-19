package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Draws existing crowd models in the shader's shadow pass. */
public final class ShadowGeometry {
    private ShadowGeometry() {}

    static void render(CrowdData.Emitter row, CrowdSampler.Ghost ghost, boolean white, Entity entity, PoseStack pose,
                       MultiBufferSource buffers, float partial, Vec3 camera, SablePlots.Frame space) {
        pose.pushPose();
        try {
            CrowdRenderSpace.translate(pose, ghost.x() - camera.x, ghost.y() - camera.y, ghost.z() - camera.z, space);
            if (entity != null && !white) {
                pose.mulPose(Axis.YP.rotation(ghost.yaw()));
                if (entity instanceof net.minecraft.world.entity.LivingEntity living) {
                    CrowdEquipmentRender.renderWithHeadPose(Minecraft.getInstance().getEntityRenderDispatcher(),
                            living, 0, 0, 0, 0, partial, pose, buffers, 15728880, row, ghost);
                } else {
                    RenderPolicy.render(Minecraft.getInstance().getEntityRenderDispatcher(), entity, 0, 0, 0, 0, partial, pose, buffers, 15728880);
                }
                return;
            }
            boolean slim = (ghost.idx() & 1) != 0;
            var model = CrowdRenderer.casterModel(slim);
            if (model == null) return;
            float weight = (float)Math.sin(ghost.gait()) * .62f * ForgeJdk.clamp(ghost.move(), 0, 1);
            model.rightArm.xRot = weight;
            model.leftArm.xRot = -weight;
            model.rightLeg.xRot = -weight * .9f;
            model.leftLeg.xRot = weight * .9f;
            model.rightArm.zRot = model.leftArm.zRot = 0;
            model.head.xRot = 0;
            model.head.yRot = (float)Math.sin(ghost.gait() * .31) * .1f * ForgeJdk.clamp(ghost.move(), 0, 1);
            pose.mulPose(Axis.YP.rotation((float)Math.PI + ghost.yaw()));
            pose.scale(-1, -1, 1);
            float scale = ghost.size() / 2;
            pose.scale(scale, scale, scale);
            pose.translate(0, -1.501, 0);
            var vertices = buffers.getBuffer(CrowdRenderer.casterType(white, slim));
            CrowdPlayerAnimation.renderPlayer(model, pose, vertices, 15728880, OverlayTexture.NO_OVERLAY, -1, false, ghost, row, buffers, true);
        } finally {
            pose.popPose();
        }
    }
}
