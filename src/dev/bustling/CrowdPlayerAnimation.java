package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.renderer.MultiBufferSource;

/** Blends the white and skinned player poses from the same motion the crowd actually follows. */
final class CrowdPlayerAnimation {
    private CrowdPlayerAnimation() {}

    record HeadPose(float pitch, float yaw, float roll) {}

    private static float sleepBlend(CrowdData.Emitter row, CrowdSampler.Ghost ghost, CrowdNavigation.MotionPose transition) {
        return transition == null ? (ghost.move() == CrowdSeat.SLEEPING ? 1 : 0) : transition.sleep;
    }

    private static final HeadPose REST = new HeadPose(0,0,0);

    static HeadPose headPose(CrowdData.Emitter row, CrowdSampler.Ghost ghost) {
        float movement = ghost.move();
        boolean sitting = movement == CrowdSeat.SITTING;
        var transition = row == null ? null : CrowdNavigation.motionPose(row, ghost.idx());
        float seat = transition == null ? (sitting ? 1 : 0) : transition.seat;
        float sleep = sleepBlend(row, ghost, transition);
        float water = (transition == null ? (CrowdWater.floating(movement) ? 1 : 0) : transition.water) * (1 - seat) * (1 - sleep);
        float turn = transition == null ? 0 : transition.turn;
        float swim = CrowdWater.swimBlend(movement);
        float walk = smooth(Math.clamp(movement, 0, 1));
        float run = smooth(CrowdPace.runBlend(movement));
        float land = Math.max(0, 1 - seat - water - sleep);
        boolean active = row == null || CrowdNavigation.activeAnimation(ghost.x(), ghost.y(), ghost.z(), row, ghost);
        boolean inFormation = row != null && CrowdNavigation.inFormation(row, ghost.idx());
        boolean child = row != null && CrowdSizes.isSmall(row, ghost.idx());
        boolean large = row != null && CrowdSizes.isLarge(row, ghost.idx());
        float idleScale = inFormation ? .14f : child ? 1.28f : large ? .45f : .62f;
        float glanceScale = inFormation ? .16f : child ? 1.38f : large ? .42f : .58f;
        double time = active ? CrowdNavigation.animationTime() : 0;
        double phase = ghost.idx() * 2.3999632297;
        float gait = ghost.gait() * (child ? 1.24f : large ? .68f : 1f);
        float stride = (float)Math.sin(gait);
        float stepCos = (float)Math.cos(gait * 2.0);
        float idleBreath = active ? (float)Math.sin(phase + time * (child ? 2.55 : large ? 1.05 : 1.75)) : 0;
        float swayIdle = active ? (float)Math.sin(time * (child ? 1.48 : large ? .50 : .85) + phase * 1.3) : 0;
        float breathe = idleBreath * ((child ? .078f : large ? .040f : .048f) * idleScale);
        float stepNod = stepCos * (child ? .068f : large ? .032f : .042f) * walk * (1f + .35f * run);
        float pitch = (breathe * (1 - walk) + stepNod - .045f * run) * (land + seat * .6f)
                - .22f * swim * water - .08f * sleep;
        float idleGlance = active
                ? ((float)Math.sin(time * (child ? 1.32 : large ? .48 : .82) + phase) * .20f
                        + (float)Math.sin(time * (child ? .58 : large ? .20 : .32) + phase * 1.9) * .14f)
                        * glanceScale * (1 - walk)
                : 0;
        float walkGlance = active
                ? ((float)Math.sin(time * (child ? 1.68 : large ? .62 : 1.05) + phase) * .11f
                        + (float)Math.sin(time * (child ? .75 : large ? .28 : .42) + phase * 1.7) * .07f)
                        * (child ? 1.35f : large ? .55f : .80f) * walk
                : 0;
        float turnLead = turn * .24f * (.35f + .65f * walk);
        float yaw = ((idleGlance + walkGlance + stride * (large ? .026f : .040f) * walk) * land + turnLead * (1 - seat * .5f)) * (1 - sleep);
        float roll = ((float)Math.cos(gait) * (child ? .054f : large ? .020f : .028f) * walk - turn * .06f * walk
                + swayIdle * (child ? .072f : large ? .022f : .032f) * idleScale * (1 - walk))
                * land * (1 - sleep);
        if (transition != null && transition.panic > .01f) {
            float alarm = transition.panic * land;
            double scan = CrowdNavigation.animationTime() * (3.35 + .15 * (ghost.idx() & 3)) + phase;
            // Ease into each glance and pause briefly before looking the other way.
            yaw += alarm * (.67f + .19f * transition.crouch)
                    * (float)Math.tanh(1.6 * Math.sin(scan + .55 * Math.sin(scan * .6)));
            pitch += alarm * (.08f + .10f * (float)Math.sin(scan * .78 + phase));
        }
        return new HeadPose(pitch, yaw, roll);
    }

    static void renderPlayer(PlayerModel<?> model, PoseStack pose, VertexConsumer vertices,
                             int light, int overlay, int color, boolean layered, CrowdSampler.Ghost ghost) {
        renderPlayer(model, pose, vertices, light, overlay, color, layered, ghost, null, null);
    }

    static void renderPlayer(PlayerModel<?> model, PoseStack pose, VertexConsumer vertices,
                             int light, int overlay, int color, boolean layered, CrowdSampler.Ghost ghost,
                             CrowdData.Emitter row, MultiBufferSource buffers) {
        renderPlayer(model, pose, vertices, light, overlay, color, layered, ghost, row, buffers, false);
    }

    static void renderPlayer(PlayerModel<?> model, PoseStack pose, VertexConsumer vertices,
                             int light, int overlay, int color, boolean layered, CrowdSampler.Ghost ghost,
                             CrowdData.Emitter row, MultiBufferSource buffers, boolean shadow) {
        var mount = row == null ? null : CrowdRoster.mount(row, ghost.idx());
        net.minecraft.world.phys.Vec3 rideOffset = mount == null || buffers == null ? null
                : CrowdMounts.playerMountOffset(row, ghost, mount);
        boolean mounted = rideOffset != null;
        float movement = ghost.move();
        boolean sitting = movement == CrowdSeat.SITTING;
        boolean floating = CrowdWater.floating(movement);
        var transition = CrowdNavigation.motionPose(row, ghost.idx());
        float seat = mounted ? 0 : (transition == null ? sitting ? 1 : 0 : transition.seat);
        float ride = mounted ? 1 : 0;
        float legSeat = Math.max(seat, ride);
        float sleep = mounted ? 0 : sleepBlend(row, ghost, transition);
        float water = (transition == null ? floating ? 1 : 0 : transition.water) * (1 - legSeat) * (1 - sleep);
        float turn = transition == null ? 0 : transition.turn;
        float swim = CrowdWater.swimBlend(movement);
        float walk = smooth(Math.clamp(movement, 0, 1));
        float run = smooth(CrowdPace.runBlend(movement));
        boolean child = row != null && CrowdSizes.isSmall(row, ghost.idx());
        boolean large = row != null && CrowdSizes.isLarge(row, ghost.idx());
        float gait = ghost.gait() * (child ? 1.24f : large ? .68f : 1f);
        float stride = (float)Math.sin(gait);
        float sway = (float)Math.cos(gait);
        float footWalk = walk * (1 - ride);
        float armSwing = stride * footWalk * ((child ? .82f : large ? .50f : .60f) + (child ? .64f : large ? .42f : .50f) * run);
        float legSwing = stride * footWalk * ((child ? .66f : large ? .46f : .56f) + (child ? .56f : large ? .40f : .48f) * run);
        float swimStroke = 1.25f * stride * swim;
        float land = Math.max(0, 1 - seat - water - sleep);
        float onFoot = Math.max(0, land - ride);
        float breastStroke = -1.7f * swim;
        boolean simplified = row != null && CrowdRenderRange.distant(ghost.x(), ghost.y(), ghost.z());
        boolean active = !simplified && (row == null || CrowdNavigation.activeAnimation(ghost.x(), ghost.y(), ghost.z(), row, ghost));
        boolean inFormation = row != null && CrowdNavigation.inFormation(row, ghost.idx());
        float idleScale = inFormation ? .14f : child ? 1.32f : large ? .45f : .60f;
        double time = active ? CrowdNavigation.animationTime() : 0;
        double phase = ghost.idx() * 2.3999632297;
        float idleWeight = active ? (1 - walk) * onFoot : 0;
        float sittingIdle = active ? (1 - walk) * legSeat : 0;
        float breath = active ? (float)Math.sin(time * (child ? 2.55 : large ? 1.05 : 1.75) + phase) : 0;
        float swayIdle = active ? (float)Math.sin(time * (child ? 1.48 : large ? .50 : .85) + phase * 1.3) : 0;
        float gestureWindow = child && active ? (float)Math.max(0, Math.sin(time * .64 + phase * 2.1)) : 0;
        float gesture = gestureWindow * gestureWindow * idleScale * idleWeight;
        float idleArmR = (breath * (child ? .15f : .075f) + swayIdle * .045f) * idleScale * idleWeight
                + breath * .028f * idleScale * sittingIdle - .32f * gesture;
        float idleArmL = (-breath * (child ? .14f : .068f) + (float)Math.cos(time * (child ? 1.18 : large ? .42 : .70) + phase) * .040f) * idleScale * idleWeight
                - breath * .024f * idleScale * sittingIdle;
        float idleArmSpread = ((child ? .045f : .022f) + .035f * (.5f + .5f * breath)) * idleScale * idleWeight + .03f * gesture;

        float strikeSwing = row == null ? 0f : CrowdNavigation.aggroSwing(row, ghost.idx());
        boolean holdingGun = row != null && CrowdNavigation.isHoldingGun(row, ghost.idx());
        boolean reloadingGun = holdingGun && CrowdNavigation.isReloadingGun(row, ghost.idx());
        boolean aimingGun = holdingGun && !reloadingGun && CrowdNavigation.isAimingGun(row, ghost.idx());
        float originalArmRY = model.rightArm.yRot;
        float originalArmLY = model.leftArm.yRot;

        if (aimingGun) {
            float recoil = strikeSwing > 0f ? -0.22f * (float)Math.sin(strikeSwing * Math.PI) : 0f;
            model.rightArm.xRot = -1.52f + recoil;
            model.leftArm.xRot = -1.42f + recoil * 0.5f;
            model.rightArm.yRot = -0.10f;
            model.leftArm.yRot = 0.46f;
        } else if (reloadingGun) {
            float cyc = (float)Math.sin(time * 9.5 + phase);
            model.rightArm.xRot = -0.98f;
            model.rightArm.yRot = -0.45f;
            model.leftArm.xRot = -1.18f + 0.25f * cyc;
            model.leftArm.yRot = 0.65f;
        } else if (holdingGun) {
            float walkCarry = armSwing * 0.16f * onFoot;
            model.rightArm.xRot = -0.78f + walkCarry + idleArmR * 0.35f;
            model.leftArm.xRot = -0.88f + walkCarry + idleArmL * 0.35f;
            model.rightArm.yRot = -0.25f;
            model.leftArm.yRot = 0.58f;
        } else if (strikeSwing > 0f) {
            float s = 1f - strikeSwing;
            model.rightArm.xRot = -2.25f + 2.35f * s;
            model.rightArm.yRot = -0.25f + 0.35f * s;
            model.leftArm.xRot = -0.55f * (float)Math.sin(strikeSwing * Math.PI);
        } else {
            model.rightArm.xRot = (armSwing - .20f * run) * onFoot + idleArmR - .14f * seat - (.44f - .06f * sway * walk) * ride
                    + (breastStroke + swimStroke) * water + (.05f + .018f * breath) * sleep;
            model.leftArm.xRot = (-armSwing - .20f * run) * onFoot + idleArmL - .14f * seat - (.44f + .06f * sway * walk) * ride
                    + (breastStroke - swimStroke) * water + (.05f - .014f * breath) * sleep;
        }
        model.rightArm.zRot = (!holdingGun && strikeSwing > 0f) ? 0.18f
                : ((inFormation ? .035f : child ? .095f : .052f) + (child ? .055f : .030f) * walk + .018f * sway * walk) * onFoot
                + idleArmSpread + .07f * legSeat + (.14f + .14f * swim) * water + .045f * sleep;
        model.leftArm.zRot = -model.rightArm.zRot + .025f * gesture;
        model.rightLeg.xRot = -legSwing * onFoot + swayIdle * .055f * idleScale * idleWeight - 1.414f * legSeat + .32f * stride * swim * water + .02f * sleep;
        model.leftLeg.xRot = legSwing * onFoot - swayIdle * .052f * idleScale * idleWeight - 1.414f * legSeat - .32f * stride * swim * water + .02f * sleep;
        model.rightLeg.yRot = .314f * legSeat;
        model.leftLeg.yRot = -.314f * legSeat;
        model.rightLeg.zRot = .079f * legSeat + Math.max(0, swayIdle) * .028f * idleScale * idleWeight;
        model.leftLeg.zRot = -.079f * legSeat + Math.min(0, swayIdle) * .028f * idleScale * idleWeight;

        var umbrella = buffers == null ? null : CrowdUmbrellas.sample(row, ghost);
        if (umbrella != null) CrowdUmbrellas.raise(model.leftArm, umbrella.blend);

        float originalHeadX = model.head.xRot;
        float originalHeadY = model.head.yRot;
        float originalHeadZ = model.head.zRot;
        float originalHatX = model.hat.xRot;
        float originalHatY = model.hat.yRot;
        float originalHatZ = model.hat.zRot;
        HeadPose head = simplified && (transition == null || transition.panic < .01f) ? REST : headPose(row, ghost);
        model.head.xRot = originalHeadX + head.pitch();
        model.head.yRot = head.yaw();
        model.head.zRot = originalHeadZ + head.roll();
        model.hat.xRot = model.head.xRot;
        model.hat.yRot = model.head.yRot;
        model.hat.zRot = model.head.zRot;
        float pitch = (.035f * walk + (large ? .020f * walk : 0) + .165f * run + breath * .026f * idleScale * (1 - walk)) * land + 1.45f * swim * water - 1.5708f * sleep;
        float roll = (-.11f * turn * (.25f + .75f * walk) + (large ? .018f : .028f) * walk * sway + swayIdle * (child ? .050f : .024f) * idleScale * (1 - walk)) * onFoot;
        double pivot = 1.501 - .751 * water;

        float crouch = transition == null ? 0 : smooth(transition.crouch) * onFoot;
        float oldBody = model.body.xRot, oldY = model.body.y, oldHead = model.head.y;
        float oldLeft = model.leftArm.y, oldRight = model.rightArm.y;
        float oldLZ = model.leftLeg.z, oldRZ = model.rightLeg.z;
        if (crouch > .001f) {
            model.body.xRot += .5f * crouch;
            model.head.y += 4.2f * crouch;
            model.body.y += 3.2f * crouch;
            model.leftArm.y += 3.2f * crouch;
            model.rightArm.y += 3.2f * crouch;
            model.leftLeg.z += 4f * crouch;
            model.rightLeg.z += 4f * crouch;
        }
        pose.pushPose();
        try {
            if (mounted) {
                float scale = CrowdSizes.renderedSize(ghost, row) / 2f;
                float inv = scale > 1e-4f ? 1f / scale : 1f;
                pose.translate(rideOffset.x * inv, -rideOffset.y * inv, -rideOffset.z * inv);
            }
            double walkBob = onFoot * walk * ((child ? .038 : large ? .010 : .014) + (child ? .028 : .014) * run) * (1 - Math.abs(sway))
                    + (child ? onFoot * walk * .014 * Math.max(0, Math.sin(gait * 2.0)) : 0);
            double idleHop = child && !inFormation && active ? .028 * Math.max(0, Math.sin(time * 2.5 + phase * 1.7)) * idleWeight : 0;
            double idleBob = ((child ? .022 : .011) * idleScale * (1 + breath) * idleWeight) + idleHop;
            pose.translate(0, pivot + .69 * seat - walkBob - idleBob - .28 * swim * water - .18 * sleep, 0);
            pose.mulPose(Axis.XP.rotation(pitch));
            pose.mulPose(Axis.ZP.rotation(roll));
            pose.translate(0, -pivot, 0);
            ClientSkinPacks.renderPlayer(model, pose, vertices, light, overlay, color, layered);
            if (!shadow && row != null) CrowdEquipmentRender.player(model, pose, buffers, light, row, ghost, umbrella != null);
            if (umbrella != null) CrowdUmbrellas.draw(model, pose, buffers, light, umbrella);
        } finally {
            model.body.xRot = oldBody;
            model.body.y = oldY;
            model.head.y = oldHead;
            model.leftArm.y = oldLeft;
            model.rightArm.y = oldRight;
            model.leftLeg.z = oldLZ;
            model.rightLeg.z = oldRZ;
            model.head.xRot = originalHeadX;
            model.head.yRot = originalHeadY;
            model.head.zRot = originalHeadZ;
            model.hat.xRot = originalHatX;
            model.hat.yRot = originalHatY;
            model.hat.zRot = originalHatZ;
            model.rightArm.yRot = originalArmRY;
            model.leftArm.yRot = originalArmLY;
            pose.popPose();
        }
        // Render mount after the player's VertexConsumer finishes so BufferSource doesn't flush it early.
        if (mounted && !shadow) CrowdMounts.renderPlayerMount(pose, buffers, light, row, ghost, mount);
    }

    private static float smooth(float amount) {
        return amount * amount * (3 - 2 * amount);
    }
}
