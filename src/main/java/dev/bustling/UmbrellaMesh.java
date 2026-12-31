package dev.bustling;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.PoseStack.Pose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;

final class UmbrellaMesh {
   private static final float OPEN_SHAFT_LENGTH = 1.1F;
   static final ResourceLocation CANOPY = RainGearItem.STANDARD_UMBRELLA.modelPart("canopy");
   static final ResourceLocation HANDLE = RainGearItem.STANDARD_UMBRELLA.modelPart("handle");
   private static BufferSource batch;
   private static final float[] RING = new float[]{1.0F, 0.7071F, 0.0F, -0.7071F, -1.0F, -0.7071F, 0.0F, 0.7071F, 1.0F, 0.7071F, 0.0F};

   static void draw(PoseStack var0, MultiBufferSource var1, int var2, CrowdUmbrellas.State var3, float var4, float var5) {
      float var6 = var3.blend;
      float var7 = 0.3F + 0.8F * var6;
      float var8 = 0.08F + 1.42F * var3.canopy;
      float var9 = var4 * var6;
      float var10 = var5 * var6;
      if (var3.simplified) {
         distant(var0.last(), var2, var3.rgb, var9, -var7, var10, var8 * 0.6F);
      } else {
         float var11 = (float)Math.sqrt(var9 * var9 + var7 * var7 + var10 * var10);
         var0.pushPose();

         try {
            var0.pushPose();

            try {
               var0.mulPose(new Quaternionf().rotationTo(0.0F, 1.0F, 0.0F, var9 / var11, -var7 / var11, var10 / var11));
               var0.scale(1.1F, var11, 1.1F);
               var0.translate(-0.5, 0.0, -0.5);
               render(HANDLE, var0, var1, var2, 16777215);
            } finally {
               var0.popPose();
            }

            var0.translate(var9, -var7, var10);
            var0.mulPose(new Quaternionf().rotationX((float) Math.PI));
            var0.scale(var8, 0.6F + 0.5F * var3.canopy, var8);
            var0.translate(-0.5, -1.0, -0.5);
            render(CANOPY, var0, var1, var2, var3.rgb);
         } finally {
            var0.popPose();
         }
      }
   }

   static void flush() {
      if (batch != null) {
         batch.endBatch();
      }
   }

   private static void distant(Pose var0, int var1, int var2, float var3, float var4, float var5, float var6) {
      if (batch == null) {
         batch = MultiBufferSource.immediate(new BufferBuilder(16384));
      }

      VertexConsumer var7 = batch.getBuffer(RenderType.entityCutoutNoCull(Compat1201.rl("bustling", "textures/entity/white.png")));

      for (int var8 = 0; var8 < 8; var8++) {
         vertex(var7, var0, var1, var2, var3, var4, var5);
         vertex(var7, var0, var1, var2, var3 + var6 * RING[var8], var4 + 0.25F, var5 + var6 * RING[var8 + 2]);
         vertex(var7, var0, var1, var2, var3 + var6 * RING[var8 + 1], var4 + 0.25F, var5 + var6 * RING[var8 + 3]);
         vertex(var7, var0, var1, var2, var3, var4, var5);
      }

      for (int var11 = 0; var11 < 2; var11++) {
         float var9 = var11 == 0 ? 0.023F : 0.0F;
         float var10 = var11 == 1 ? 0.023F : 0.0F;
         vertex(var7, var0, var1, 8803128, -var9, 0.0F, -var10);
         vertex(var7, var0, var1, 8803128, var9, 0.0F, var10);
         vertex(var7, var0, var1, 8803128, var3 + var9, var4, var5 + var10);
         vertex(var7, var0, var1, 8803128, var3 - var9, var4, var5 - var10);
      }
   }

   private static void vertex(VertexConsumer var0, Pose var1, int var2, int var3, float var4, float var5, float var6) {
      var0.vertex(var1.pose(), var4, var5, var6)
         .color((var3 >> 16) & 255, (var3 >> 8) & 255, var3 & 255, 255)
         .uv(0.5F, 0.5F)
         .overlayCoords(OverlayTexture.NO_OVERLAY)
         .uv2(var2)
         .normal(var1.normal(), 0.0F, -1.0F, 0.0F)
         .endVertex();
   }

   private static void render(ResourceLocation var0, PoseStack var1, MultiBufferSource var2, int var3, int var4) {
      Minecraft var5 = Minecraft.getInstance();
      var5.getBlockRenderer()
         .getModelRenderer()
         .renderModel(
            var1.last(),
            var2.getBuffer(Sheets.cutoutBlockSheet()),
            null,
            var5.getModelManager().getModel(var0),
            (var4 >> 16 & 0xFF) / 255.0F,
            (var4 >> 8 & 0xFF) / 255.0F,
            (var4 & 0xFF) / 255.0F,
            var3,
            OverlayTexture.NO_OVERLAY
         );
   }
}
