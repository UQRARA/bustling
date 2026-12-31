package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Renders crowd shadow-caster geometry (including mounts for both Player and YSM/Mob riders) in shader shadow passes. */
public final class ShadowGeometry {
    private ShadowGeometry() {}

    static void render(CrowdData.Emitter row, CrowdSampler.Ghost ghost, boolean white, Entity entity,
                       PoseStack pose, MultiBufferSource buffers, float partialTick, Vec3 camera,
                       SablePlots.Frame frame) {
        pose.pushPose();
        try {
            CrowdRenderSpace.translate(pose,
                    ghost.x() - camera.x,
                    ghost.y() - camera.y,
                    ghost.z() - camera.z,
                    frame);
            if (entity != null && !white) {
                pose.mulPose(Axis.YP.rotation(ghost.yaw()));
                // Route through CrowdEquipmentRender.mob so mounted YSM/Mob riders cast both mount and saddle-lifted rider shadows.
                CrowdEquipmentRender.mob(Minecraft.getInstance().getEntityRenderDispatcher(),
                        entity, 0.0, 0.0, 0.0, 0.0f, partialTick, pose, buffers, 15728880, row, ghost);
                return;
            }
            boolean slim = (ghost.idx() & 1) != 0;
            PlayerModel<?> model = CrowdRenderer.casterModel(slim);
            if (model == null) return;
            pose.mulPose(Axis.YP.rotation((float) Math.PI + ghost.yaw()));
            pose.scale(-1.0f, -1.0f, 1.0f);
            float s = ghost.size() / 2.0f;
            pose.scale(s, s, s);
            pose.translate(0.0, -1.501, 0.0);
            VertexConsumer vc = buffers.getBuffer(CrowdRenderer.casterType(white, slim));
            CrowdPlayerAnimation.renderPlayer(model, pose, vc, 15728880, OverlayTexture.NO_OVERLAY,
                    -1, false, ghost, row, buffers, true);
        } finally {
            pose.popPose();
        }
    }
}
