package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import org.joml.Quaternionf;

/** The same baked cubes and block-atlas lighting as a vanilla held item. */
final class UmbrellaMesh {
    static final ModelResourceLocation CANOPY = RainGearItem.STANDARD_UMBRELLA.modelPart("canopy");
    static final ModelResourceLocation HANDLE = RainGearItem.STANDARD_UMBRELLA.modelPart("handle");

    static void draw(PoseStack pose, MultiBufferSource buffers, int light, CrowdUmbrellas.State state, float offsetX, float offsetZ) {
        float open = state.blend;
        float top = -.30f - .82f * open;
        float width = .08f + 1.44f * open;
        float dx = offsetX * open, dz = offsetZ * open;
        pose.pushPose();
        try {
            pose.translate(dx, top, dz);
            pose.mulPose(Axis.XP.rotationDegrees(180));
            pose.scale(width, 1, width);
            pose.translate(-.5, -1, -.5);
            render(CANOPY, pose, buffers, light, state.rgb);
        } finally { pose.popPose(); }
        float length = (float)Math.sqrt(dx * dx + top * top + dz * dz);
        pose.pushPose();
        try {
            pose.mulPose(new Quaternionf().rotationTo(0, 1, 0, dx / length, top / length, dz / length));
            pose.scale(.75f, length, .75f);
            pose.translate(-.5, -.06, -.5);
            render(HANDLE, pose, buffers, light, 0xffffff);
        } finally { pose.popPose(); }
    }

    private static void render(ModelResourceLocation part, PoseStack pose, MultiBufferSource buffers, int light, int rgb) {
        var mc = Minecraft.getInstance();
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(Sheets.cutoutBlockSheet()),
                null, mc.getModelManager().getModel(part), (rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f,
                (rgb & 255) / 255f, light, OverlayTexture.NO_OVERLAY);
    }
}
