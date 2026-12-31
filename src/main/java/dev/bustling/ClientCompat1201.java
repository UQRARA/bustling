package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.RenderType;

/** Client-only Minecraft 1.20.1 compatibility helpers for Fabric (isolated from Compat1201 for dedicated server safety). */
public final class ClientCompat1201 {
    private ClientCompat1201() {}

    public static void renderModel(EntityModel<?> model, PoseStack pose, VertexConsumer vc, int light, int overlay, int packedArgb) {
        float a = ((packedArgb >>> 24) & 0xFF) / 255.0F;
        float r = ((packedArgb >>> 16) & 0xFF) / 255.0F;
        float g = ((packedArgb >>> 8) & 0xFF) / 255.0F;
        float b = (packedArgb & 0xFF) / 255.0F;
        model.renderToBuffer(pose, vc, light, overlay, r, g, b, a);
    }

    public static void renderPart(ModelPart part, PoseStack pose, VertexConsumer vc, int light, int overlay, int packedArgb) {
        float a = ((packedArgb >>> 24) & 0xFF) / 255.0F;
        float r = ((packedArgb >>> 16) & 0xFF) / 255.0F;
        float g = ((packedArgb >>> 8) & 0xFF) / 255.0F;
        float b = (packedArgb & 0xFF) / 255.0F;
        part.render(pose, vc, light, overlay, r, g, b, a);
    }

    public static void setRect(AbstractWidget widget, int width, int height, int x, int y) {
        widget.setX(x);
        widget.setY(y);
        widget.setWidth(width);
        widget.height = height;
    }

    public static boolean sortOnUpload(RenderType rt) {
        return rt != null && ((dev.bustling.mixin.RenderTypeAccessor) (Object) rt).bustling$sortOnUpload();
    }
}
