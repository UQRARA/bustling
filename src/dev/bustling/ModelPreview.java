package dev.bustling;

import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.Entity;

final class ModelPreview {
    private static final int FULL_LIGHT = 0xF000F0;

    private ModelPreview() {}

    static void skin(GuiGraphics g, SkinLibrary.Skin skin, double x, double floor, float scale, float spin) {
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        var layer = RenderType.entityCutoutNoCull(skin.texture());
        var pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(x, floor, 200);
            pose.scale(scale, scale, scale);
            pose.mulPose(Axis.YP.rotationDegrees(spin));
            pose.translate(0, -1.5, 0);
            ClientSkinPacks.renderPlayer(ClientSkinPacks.previewModel(skin.slim()), pose, buffers.getBuffer(layer),
                    FULL_LIGHT, OverlayTexture.NO_OVERLAY, -1, true);
        } finally {
            pose.popPose();
            buffers.endBatch(layer);
        }
    }

    static void entity(GuiGraphics g, Entity entity, double x, double floor, float scale, float spin, long time) {
        entity.setPos(0, 0, 0);
        entity.setYRot(0);
        entity.setXRot(0);
        entity.setOldPosAndRot();
        entity.setCustomName(null);
        entity.setCustomNameVisible(false);
        entity.tickCount = (int)(time % 100000L / 50L);
        var mc = Minecraft.getInstance();
        var buffers = mc.renderBuffers().bufferSource();
        var pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(x, floor, 200);
            pose.scale(scale, -scale, scale);
            pose.mulPose(Axis.YP.rotationDegrees(spin));
            RenderPolicy.renderNpcAware(mc.getEntityRenderDispatcher(), entity, 0, 0, 0, 0, 1, pose, buffers, FULL_LIGHT);
        } finally {
            pose.popPose();
            buffers.endBatch();
        }
    }
}
