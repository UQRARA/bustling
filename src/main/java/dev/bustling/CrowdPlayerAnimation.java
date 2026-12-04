package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.renderer.MultiBufferSource;

/** Blends the white and skinned player poses from the same motion the crowd actually follows. */
final class CrowdPlayerAnimation {
    private CrowdPlayerAnimation() {}

    static void renderPlayer(PlayerModel<?> model, PoseStack pose, VertexConsumer vertices,
                             int light, int overlay, int color, boolean layered, CrowdSampler.Ghost ghost) {
        renderPlayer(model, pose, vertices, light, overlay, color, layered, ghost, null, null);
    }

    static void renderPlayer(PlayerModel<?> model, PoseStack pose, VertexConsumer vertices,
                             int light, int overlay, int color, boolean layered, CrowdSampler.Ghost ghost,
                             CrowdData.Emitter row, MultiBufferSource buffers) {
        float movement = ghost.move();
        boolean sitting = movement == CrowdSeat.SITTING;
        boolean floating = CrowdWater.floating(movement);
        var transition = CrowdNavigation.motionPose(row, ghost.idx());
        float seat = transition == null ? sitting ? 1 : 0 : transition.seat;
        float water = (transition == null ? floating ? 1 : 0 : transition.water) * (1 - seat);
        float turn = transition == null ? 0 : transition.turn;
        float swim = CrowdWater.swimBlend(movement);
        float walk = smooth(ForgeJdk.clamp(movement, 0, 1));
        float run = smooth(CrowdPace.runBlend(movement));
        float stride = (float)Math.sin(ghost.gait());
        float sway = (float)Math.cos(ghost.gait());
        float armSwing = stride * walk * (.63f + .53f * run);
        float legSwing = stride * walk * (.57f + .49f * run);
        float swimStroke = 1.25f * stride * swim;
        float land = 1 - seat - water;
        float breastStroke = -1.7f * swim;

        model.rightArm.xRot = (armSwing - .20f * run) * land - .14f * seat + (breastStroke + swimStroke) * water;
        model.leftArm.xRot = (-armSwing - .20f * run) * land - .14f * seat + (breastStroke - swimStroke) * water;
        model.rightArm.zRot = (.055f + .035f * walk + .022f * sway * walk) * land
                + .07f * seat + (.14f + .14f * swim) * water;
        model.leftArm.zRot = -model.rightArm.zRot;
        model.rightLeg.xRot = -legSwing * land - 1.414f * seat + .32f * stride * swim * water;
        model.leftLeg.xRot = legSwing * land - 1.414f * seat - .32f * stride * swim * water;
        model.rightLeg.yRot = .314f * seat;
        model.leftLeg.yRot = -.314f * seat;
        model.rightLeg.zRot = .079f * seat;
        model.leftLeg.zRot = -.079f * seat;

        float originalHead = model.head.xRot;
        float breathe = transition == null ? 0
                : (float)Math.sin(ghost.idx() * 2.3999632297 + CrowdNavigation.animationTime() * 2.2) * .016f;
        model.head.xRot += (breathe * (1 - walk) + walk * sway * .025f) * land - .2f * swim * water;
        float pitch = (.035f * walk + .165f * run) * land + 1.45f * swim * water;
        float roll = (-.11f * turn * (.25f + .75f * walk) + .028f * walk * sway) * land;
        double pivot = 1.501 - .751 * water;

        pose.pushPose();
        try {
            double bob = land * walk * (.015 + .015 * run) * (1 - Math.abs(sway));
            pose.translate(0, pivot + .69 * seat - bob - .28 * swim * water, 0);
            pose.mulPose(Axis.XP.rotation(pitch));
            pose.mulPose(Axis.ZP.rotation(roll));
            pose.translate(0, -pivot, 0);
            draw(model, pose, vertices, light, overlay, color, layered, ghost, row, buffers);
        } finally {
            model.head.xRot = originalHead;
            pose.popPose();
        }
    }

    private static float smooth(float amount) {
        return amount * amount * (3 - 2 * amount);
    }

    private static void draw(PlayerModel<?> model, PoseStack pose, VertexConsumer vertices,
                             int light, int overlay, int color, boolean layered, CrowdSampler.Ghost ghost,
                             CrowdData.Emitter row, MultiBufferSource buffers) {
        ClientSkinPacks.renderPlayer(model, pose, vertices, light, overlay, color, layered);
        if (row != null) CrowdEquipmentRender.player(model, pose, buffers, light, row, ghost);
    }
}
