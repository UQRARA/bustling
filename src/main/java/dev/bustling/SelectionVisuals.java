package dev.bustling;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

public final class SelectionVisuals {
   private static final double VIEW_DISTANCE = 128.0;

   private SelectionVisuals() {
   }

   public static boolean visibleEmitter(CrowdData.Emitter var0) {
      Minecraft var1 = Minecraft.getInstance();
      return var0.enabled
         && !DiffuserData.isDiffuser(var0)
         && var1.level != null
         && var1.level.dimension().location().toString().equals(var0.dim)
         && (
            !var0.isLine()
               || var0 != SelectionTool.activePath
               || ToolConfig.mode != ToolConfig.Mode.PATH
               || var1.player == null
               || !ToolItems.isRegion(var1.player.getMainHandItem())
         );
   }

   static double distanceSquared(Vec3 var0, double[] var1, double[] var2) {
      double var3 = var2[0] - var1[0];
      double var5 = var2[1] - var1[1];
      double var7 = var2[2] - var1[2];
      double var9 = var0.x - var1[0];
      double var11 = var0.y - var1[1];
      double var13 = var0.z - var1[2];
      double var15 = var3 * var3 + var5 * var5 + var7 * var7;
      double var17 = var15 < 1.0E-12 ? 0.0 : Math.max(0.0, Math.min(1.0, (var9 * var3 + var11 * var5 + var13 * var7) / var15));
      var9 -= var17 * var3;
      var11 -= var17 * var5;
      var13 -= var17 * var7;
      return var9 * var9 + var11 * var11 + var13 * var13;
   }

   public static void drawPath(
      VertexConsumer var0, Matrix4f var1, Vec3 var2, List<double[]> var3, float var4, float var5, float var6, float var7, boolean var8, double var9
   ) {
      if (var3 != null && !var3.isEmpty()) {
         int var11 = var3.size() - 1;
         double[] var12 = (double[])Compat1201.first(var3);
         double[] var13 = (double[])Compat1201.last(var3);
         boolean var14 = var11 >= 3 && Math.hypot(var12[0] - var13[0], var12[2] - var13[2]) < 0.05;
         double var15 = 128.0 + var9 * 2.2;
         double var17 = var15 * var15;
         double[] var19 = null;

         for (int var20 = 0; var20 < var11; var20++) {
            double[] var21 = (double[])var3.get(var20);
            double[] var22 = (double[])var3.get(var20 + 1);
            if (distanceSquared(var2, var21, var22) > var17) {
               var19 = null;
            } else {
               double[] var23 = var19 == null ? join(var3, var20, var14, var9) : var19;
               double[] var24 = join(var3, var20 + 1, var14, var9);
               float var25 = (float)(var21[1] + 0.07);
               float var26 = (float)(var22[1] + 0.07);
               SelectionRenderer.quad(
                  var0,
                  var1,
                  (float)(var21[0] + var23[0]),
                  var25,
                  (float)(var21[2] + var23[1]),
                  (float)(var21[0] - var23[0]),
                  var25,
                  (float)(var21[2] - var23[1]),
                  (float)(var22[0] - var24[0]),
                  var26,
                  (float)(var22[2] - var24[1]),
                  (float)(var22[0] + var24[0]),
                  var26,
                  (float)(var22[2] + var24[1]),
                  var5,
                  var6,
                  var7,
                  var4 * 0.42F
               );
               SelectionRenderer.thickSeg(
                  var0,
                  var1,
                  var2,
                  new double[]{var21[0], var21[1] + 0.25, var21[2]},
                  new double[]{var22[0], var22[1] + 0.25, var22[2]},
                  var5,
                  var6,
                  var7,
                  var4,
                  var8 ? 0.081 : 0.045
               );
               var19 = var24;
            }
         }

         if (!var14 && var11 > 0) {
            cap(var0, var1, var2, var12, (double[])var3.get(1), var9, var5, var6, var7, var4 * 0.42F);
            cap(var0, var1, var2, var13, (double[])var3.get(var11 - 1), var9, var5, var6, var7, var4 * 0.42F);
         }

         for (int var27 = 0; var27 <= (var14 ? var11 - 1 : var11); var27++) {
            double[] var28 = (double[])var3.get(var27);
            if (distanceSquared(var2, var28, var28) <= var17) {
               NodeTool.markControl(var0, var1, var28, var5, var6, var7, var4, var3);
            }
         }
      }
   }

   private static double[] join(List<double[]> var0, int var1, boolean var2, double var3) {
      int var5 = var0.size() - 1;
      double[] var6 = (double[])var0.get(var1);
      double[] var7 = var1 > 0 ? (double[])var0.get(var1 - 1) : (var2 ? (double[])var0.get(var5 - 1) : null);
      double[] var8 = var1 < var5 ? (double[])var0.get(var1 + 1) : (var2 ? (double[])var0.get(1) : null);
      double[] var9 = var7 == null ? null : normal(var7, var6);
      double[] var10 = var8 == null ? null : normal(var6, var8);
      if (var9 == null) {
         var9 = var10;
      }

      if (var10 == null) {
         var10 = var9;
      }

      if (var9 == null) {
         return new double[]{0.0, var3};
      } else {
         double var11 = var9[0] + var10[0];
         double var13 = var9[1] + var10[1];
         double var15 = Math.hypot(var11, var13);
         if (var15 < 1.0E-6) {
            return new double[]{var9[0] * var3, var9[1] * var3};
         } else {
            double var17 = Math.min(2.2, 2.0 / var15) * var3 / var15;
            return new double[]{var11 * var17, var13 * var17};
         }
      }
   }

   private static double[] normal(double[] var0, double[] var1) {
      double var2 = var1[0] - var0[0];
      double var4 = var1[2] - var0[2];
      double var6 = Math.hypot(var2, var4);
      return var6 > 1.0E-6 ? new double[]{-var4 / var6, var2 / var6} : null;
   }

   private static void cap(
      VertexConsumer var0, Matrix4f var1, Vec3 var2, double[] var3, double[] var4, double var5, float var7, float var8, float var9, float var10
   ) {
      double var11 = 128.0 + var5;
      if (!(distanceSquared(var2, var3, var3) > var11 * var11)) {
         double var13 = Math.atan2(var3[2] - var4[2], var3[0] - var4[0]) - (Math.PI / 2);
         float var15 = (float)var3[0];
         float var16 = (float)(var3[1] + 0.07);
         float var17 = (float)var3[2];
         float var18 = (float)(var3[0] + Math.cos(var13) * var5);
         float var19 = (float)(var3[2] + Math.sin(var13) * var5);

         for (int var20 = 1; var20 <= 10; var20++) {
            double var21 = var13 + var20 * Math.PI / 10.0;
            float var23 = (float)(var3[0] + Math.cos(var21) * var5);
            float var24 = (float)(var3[2] + Math.sin(var21) * var5);
            SelectionRenderer.quad(var0, var1, var15, var16, var17, var18, var16, var19, var23, var16, var24, var23, var16, var24, var7, var8, var9, var10);
            var18 = var23;
            var19 = var24;
         }
      }
   }
}
