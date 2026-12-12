package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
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

    private static void render(ModelResourceLocation part, PoseStack pose, MultiBufferSource buffers, int light, int rgb) {
        var mc = Minecraft.getInstance();
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(Sheets.cutoutBlockSheet()),
                null, mc.getModelManager().getModel(part), (rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f,
                (rgb & 255) / 255f, light, OverlayTexture.NO_OVERLAY);
    }
}
