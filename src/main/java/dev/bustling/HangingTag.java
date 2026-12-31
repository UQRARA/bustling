package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

final class HangingTag {
   private static final ResourceLocation TEXTURE = Compat1201.rl("bustling", "textures/gui/axle_tag.png");
   private long lastMs;
   private double swing = 0.166;
   private double speed;
   private double turn = 0.105;
   private double spin;
   private boolean near;
   private long lastNudge;

   void tug() {
      this.speed = Compat1201.clamp(this.speed + 0.77, -0.78, 0.78);
      this.spin = Compat1201.clamp(this.spin - 0.25, -0.55, 0.55);
   }

   private void advance(long var1, boolean var3, double var4, double var6) {
      double var8 = this.lastMs == 0L ? 0.0 : Compat1201.clamp((var1 - this.lastMs) * 0.001, 0.0, 0.12);
      this.lastMs = var1;
      if (var3 && !this.near && var1 - this.lastNudge > 900L) {
         this.speed = Math.min(0.65, this.speed + 0.3);
         this.lastNudge = var1;
      }

      this.near = var3;
      double var10 = 10.0 * var6;
      double var12 = var10 + var6 * var6 * 932.0 / (12.0 * var10);
      double var14 = 790.0 * var6;

      while (var8 > 0.0) {
         double var16 = Math.min(var8, 0.005555555555555556);
         double var18 = Math.sin(this.swing - this.turn);
         double var20 = Math.cos(this.swing - this.turn);
         double var22 = -var14 * Math.sin(this.swing) - var10 * this.spin * this.spin * var18;
         double var24 = -var14 * Math.sin(this.turn) + var4 * this.speed * this.speed * var18;
         double var26 = (var24 - var20 * var22) / (var12 - var10 * var20 * var20);
         double var28 = (var22 - var10 * var20 * var26) / var4;
         double var30 = 2.6 * (this.spin - this.speed);
         this.speed = this.speed + var16 * (var28 - 1.65 * this.speed + var30 * var10 / var4);
         this.spin = this.spin + var16 * (var26 - 1.65 * this.spin - var30);
         this.swing = this.swing + var16 * this.speed;
         this.turn = this.turn + var16 * this.spin;
         var8 -= var16;
      }
   }

   private static void strip(
      VertexConsumer var0,
      Matrix4f var1,
      int var2,
      float var3,
      float var4,
      float var5,
      float var6,
      float var7,
      float var8,
      float var9,
      float var10,
      float var11
   ) {
      var0.vertex(var1, var4 - var3 * var6, var5 - var3 * var7, 0.0F).color(var2).endVertex();
      var0.vertex(var1, var8 - var3 * var10, var9 - var3 * var11, 0.0F).color(var2).endVertex();
      var0.vertex(var1, var8 + var3 * var10, var9 + var3 * var11, 0.0F).color(var2).endVertex();
      var0.vertex(var1, var4 + var3 * var6, var5 + var3 * var7, 0.0F).color(var2).endVertex();
   }

   private static void cord(GuiGraphics var0, float var1, float var2, float var3, float var4, boolean var5) {
      VertexConsumer var6 = var0.bufferSource().getBuffer(RenderType.gui());
      Matrix4f var7 = var0.pose().last().pose();
      float var8 = 0.0F;
      float var9 = 0.0F;
      float var10 = 0.0F;
      float var11 = 0.0F;

      for (int var12 = 0; var12 <= 12; var12++) {
         float var13 = var12 / 12.0F;
         float var14 = 4.0F * var13 * (1.0F - var13);
         float var15 = var1 * var13 + var14 * var3;
         float var16 = var2 * var13;
         float var17 = var1 + 4.0F * (1.0F - 2.0F * var13) * var3;
         float var18 = (float)(1.0 / Math.hypot(var2, var17));
         float var19 = var2 * var18;
         float var20 = -var17 * var18;
         if (var12 > 0) {
            int var21 = var5 ? -15325385 : -14214120;
            int var22 = var5 ? (var12 < 5 ? -9202781 : -6703425) : (var12 < 5 ? -5408439 : -2973076);
            strip(var6, var7, var21, 1.16F * var4, var8, var9, var10, var11, var15, var16, var19, var20);
            strip(var6, var7, var22, 0.51F * var4, var8, var9, var10, var11, var15, var16, var19, var20);
         }

         var8 = var15;
         var9 = var16;
         var10 = var19;
         var11 = var20;
      }
   }

   void render(GuiGraphics var1, int var2, int var3, int var4, int var5, int var6, long var7, boolean var9) {
      float var10 = WheelSet.axleX(var4) - 8.0F;
      float var11 = WheelSet.centreY(var4, var5, 2) + 5.0F;
      float var12 = Math.min(var1.guiHeight() - 3, var6 - 3) - var11;
      float var13 = Math.min(0.875F, Math.min(var12 / 59.0F, (var4 - 7.0F) / 20.0F));
      if (!(var13 < 0.56F)) {
         float var14 = 36.0F * var13;
         boolean var15 = UiStyle.orbit();
         boolean var16 = Math.abs(var2 - var10 + var14 * Math.sin(this.swing)) < 7.0F * var13 && Math.abs(var3 - var11 - var14 - 10.0F * var13) < 12.0F * var13;
         this.advance(var7, var9 || var16, var14, var13);
         float var17 = PanelSkin.hc ? 0.0F : (float)this.swing;
         float var18 = PanelSkin.hc ? 0.0F : (float)this.turn;
         float var19 = -var14 * (float)Math.sin(var17);
         float var20 = var14 * (float)Math.cos(var17);
         float var21 = var19 + 8.0F * var13 - 23.0F * var13 * Math.min(0.0F, var18);
         if (var21 > 12.5F) {
            float var22 = 5.5F / (var21 - 8.0F * var13);
            var19 *= var22;
            var18 *= var22;
            var20 = (float)Math.sqrt(var14 * var14 - var19 * var19);
         }

         float var29 = PanelSkin.hc ? 0.0F : (float)(0.42 * var13 * Math.tanh(this.speed - this.spin));
         PoseStack var23 = var1.pose();
         var23.pushPose();

         try {
            var23.translate(var10, var11, 0.0F);
            cord(var1, var19, var20, var29, var13, var15);
            int var24 = var15 ? -15455940 : -13622758;
            int var25 = var15 ? -8213314 : -4356277;
            var1.fill(0, -3, 6, 0, var24);
            var1.fill(-2, -2, 2, 2, var24);
            var1.fill(0, -2, 5, -1, var25);
            var1.fill(-1, -1, 1, 1, var15 ? -3742488 : -1195394);
            var1.flush();
            var23.translate(var19, var20, 0.0F);
            var23.mulPose(Axis.ZP.rotation(var18));
            var23.scale(var13, var13, 1.0F);
            var1.blit(TEXTURE, -8, -3, 16, 26, var15 ? 16.0F : 0.0F, 0.0F, 16, 26, 32, 26);
         } finally {
            var23.popPose();
         }

         if (Math.abs(var2 - var10 - var19 + 10.0F * var13 * Math.sin(var18)) <= 7.0F * var13
            && Math.abs(var3 - var11 - var20 - 10.0F * var13) <= 12.0F * var13) {
            var1.flush();
            UiKit.tooltip(var1, Texts.tr("world.tag_hint"), var2, var3);
         }
      }
   }
}
