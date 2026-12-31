package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent.Stage;
import org.joml.Matrix4f;

public final class SelectionRenderer {
   private static final float AREA_R = 0.3F;
   private static final float AREA_G = 0.85F;
   private static final float AREA_B = 1.0F;
   private static final float PATH_R = 1.0F;
   private static final float PATH_G = 0.9F;
   private static final float PATH_B = 0.25F;
   private static final float DEL_R = 1.0F;
   private static final float DEL_G = 0.22F;
   private static final float DEL_B = 0.18F;
   private static final double AREA_HEIGHT = 1.9;
   private static final double LINE_HALF = 0.045;
   private static final float FILL_ALPHA = 0.35F;
   private static final double MAX_DRAW_DIST = 128.0;
   private static final boolean LANE_LOG = System.getProperty("bustling.perf") != null;
   private static final boolean SHOW_ALWAYS = System.getProperty("bustling.showsel") != null;

   private SelectionRenderer() {
   }

   public static void onRenderLevel(RenderLevelStageEvent var0) {
      if (ToolAim.previewEnabled(var0)) {
         if (var0.getStage() == Stage.AFTER_TRANSLUCENT_BLOCKS) {
            Minecraft var1 = Minecraft.getInstance();
            if (var1.level != null && var1.player != null) {
               ItemStack var2 = var1.player.getMainHandItem();
               boolean var3 = ToolItems.isRegion(var2);
               boolean var4 = ToolItems.isObject(var2) || ToolItems.isCopy(var2);
               if (var3 || var4 || SHOW_ALWAYS | ToolAim.holdingTool()) {
                  ToolConfig.Mode var5 = ToolAim.selectionMode();
                  double[] var6 = lookPoint(var1);
                  Vec3 var7 = var6 == null ? null : new Vec3(var6[0], var6[1], var6[2]);
                  CrowdData.Emitter var8 = null;
                  float var9 = 1.0F;
                  float var10 = 0.22F;
                  float var11 = 0.18F;
                  CrowdData.Emitter var12 = var6 == null ? null : ToolAim.highlightShape(var6);
                  if (ToolItems.isObject(var2)) {
                     var8 = ToolAim.editingSelection();
                     var9 = 0.35F;
                     var10 = 1.0F;
                     var11 = 0.45F;
                  }

                  if (var12 != null) {
                     var8 = var12;
                     var9 = 0.35F;
                     var10 = 1.0F;
                     var11 = 0.45F;
                  }

                  HoverInfo.set(var12 == null ? null : var12.id, var12 != null && var12 == ToolAim.editingSelection());
                  if (var5 == ToolConfig.Mode.DELETE && var7 != null) {
                     var8 = ToolAim.deletionHighlight();
                     var9 = 1.0F;
                     var10 = 0.22F;
                     var11 = 0.18F;
                  }

                  Vec3 var13 = var0.getCamera().getPosition();
                  PoseStack var14 = var0.getPoseStack();
                  BufferSource var15 = var1.renderBuffers().bufferSource();
                  VertexConsumer var16 = var15.getBuffer(OverlayQuads.layer());
                  var14.pushPose();
                  var14.translate(-var13.x, -var13.y, -var13.z);
                  Matrix4f var17 = var14.last().pose();

                  for (CrowdData.Emitter var19 : CrowdData.EMITTERS) {
                     if (NodeTool.visibleEmitter(var19)) {
                        boolean var20 = var19 == var8;
                        float var21 = var20 ? 1.0F : 0.55F;
                        float var22 = var20 ? var9 : (var19.isLine() ? 1.0F : 0.3F);
                        float var23 = var20 ? var10 : (var19.isLine() ? 0.9F : 0.85F);
                        float var24 = var20 ? var11 : (var19.isLine() ? 0.25F : 1.0F);
                        if (var19.isLine()) {
                           if (NodeTool.previewPath(var19) != null && NodeTool.previewPath(var19).size() >= 2) {
                              pathShape(var16, var17, var13, NodeTool.previewPath(var19), var21, var22, var23, var24, var20, Math.max(0.5, var19.width) / 2.0);
                           }
                        } else {
                           double[] var25 = var19.a;
                           double[] var26 = var19.b;
                           double[] var10001 = new double[]{(var25[0] + var26[0]) * 0.5, (var25[1] + var26[1]) * 0.5, (var25[2] + var26[2]) * 0.5};
                           if (!LayoutSurface.previewFar(var13, var19)) {
                              areaShape(var16, var17, var13, var25, var26, var21, var22, var23, var24, var20);
                           }
                        }
                     }
                  }

                  if (var3 && var5 == ToolConfig.Mode.PATH) {
                     List var28 = SelectionTool.pathPoints();
                     pathShape(var16, var17, var13, var28, 1.0F, 1.0F, 0.9F, 0.25F, false, Math.max(0.5, ToolConfig.width) / 2.0);
                     if (!var28.isEmpty() && var6 != null) {
                        double[] var30 = (double[])var28.get(var28.size() - 1);
                        thickSeg(var16, var17, var13, var30, var6, 1.0F, 0.9F, 0.25F, 0.75F, 0.045);
                     }
                  } else if (var3 && var5 == ToolConfig.Mode.AREA) {
                     List<double[]> var27 = PolygonTool.legacyPreviewPoints();
                     if (var27.size() == 1 && var6 != null) {
                        areaShape(var16, var17, var13, (double[])var27.get(0), var6, 1.0F, 0.3F, 0.85F, 1.0F, false);
                     } else {
                        for (double[] var31 : var27) {
                           marker(var16, var17, var31, 0.3F, 0.85F, 1.0F, 1.0F);
                        }
                     }
                  }

                  PolygonTool.drawDraft(var16, var17, var13, var6);
                  var14.popPose();
                  var15.endBatch(OverlayQuads.layer());
               }
            }
         }
      }
   }

   private static CrowdData.Emitter pickAt(double[] var0) {
      return PolygonTool.pickAt(var0);
   }

   private static List<double[]> partialLane(List<double[]> var0, double var1) {
      ArrayList var3 = new ArrayList();
      if (var0.isEmpty()) {
         return var3;
      } else {
         var3.add((double[])var0.get(0));
         double var4 = 0.0;

         for (int var6 = 0; var6 + 1 < var0.size(); var6++) {
            var4 += Math.hypot(
               ((double[])var0.get(var6 + 1))[0] - ((double[])var0.get(var6))[0], ((double[])var0.get(var6 + 1))[2] - ((double[])var0.get(var6))[2]
            );
         }

         double var17 = Math.max(0.05, var1) * var4;
         double var8 = 0.0;

         for (int var10 = 0; var10 + 1 < var0.size(); var10++) {
            double[] var11 = (double[])var0.get(var10);
            double[] var12 = (double[])var0.get(var10 + 1);
            double var13 = Math.hypot(var12[0] - var11[0], var12[2] - var11[2]);
            if (!(var8 + var13 <= var17)) {
               double var15 = var13 < 1.0E-6 ? 0.0 : (var17 - var8) / var13;
               var3.add(
                  new double[]{var11[0] + (var12[0] - var11[0]) * var15, var11[1] + (var12[1] - var11[1]) * var15, var11[2] + (var12[2] - var11[2]) * var15}
               );
               break;
            }

            var3.add(var12);
            var8 += var13;
         }

         return var3;
      }
   }

   private static double distToSeg(double var0, double var2, double var4, double var6, double var8, double var10) {
      double var12 = var8 - var4;
      double var14 = var10 - var6;
      double var16 = var12 * var12 + var14 * var14;
      if (var16 < 1.0E-9) {
         return Math.hypot(var0 - var4, var2 - var6);
      } else {
         double var18 = ((var0 - var4) * var12 + (var2 - var6) * var14) / var16;
         var18 = Math.max(0.0, Math.min(1.0, var18));
         return Math.hypot(var0 - (var4 + var12 * var18), var2 - (var6 + var14 * var18));
      }
   }

   private static boolean farFrom(Vec3 var0, double[] var1) {
      double var2 = var1[0] - var0.x;
      double var4 = var1[1] - var0.y;
      double var6 = var1[2] - var0.z;
      return var2 * var2 + var4 * var4 + var6 * var6 > 16384.0;
   }

   private static double[] lookPoint(Minecraft var0) {
      Vec3 var1 = ToolAim.previewRay(var0.player, 70.0);
      return var1 == null ? null : new double[]{var1.x, var1.y, var1.z};
   }

   private static void areaShape(
      VertexConsumer var0, Matrix4f var1, Vec3 var2, double[] var3, double[] var4, float var5, float var6, float var7, float var8, boolean var9
   ) {
      if (!PolygonTool.drawRegion(var0, var1, var2, var3, var4, var5, var6, var7, var8, var9)) {
         double var10 = Math.min(var3[0], var4[0]);
         double var12 = Math.max(var3[0], var4[0]);
         double var14 = Math.min(var3[2], var4[2]);
         double var16 = Math.max(var3[2], var4[2]);
         float var18 = (float)(Math.min(var3[1], var4[1]) + 0.04);
         quad(
            var0,
            var1,
            (float)var10,
            var18,
            (float)var14,
            (float)var12,
            var18,
            (float)var14,
            (float)var12,
            var18,
            (float)var16,
            (float)var10,
            var18,
            (float)var16,
            var6,
            var7,
            var8,
            Math.min(1.0F, var5 * 0.42F)
         );
         double[][] var19 = new double[][]{{var10, var14}, {var12, var14}, {var12, var16}, {var10, var16}};

         for (int var20 = 0; var20 < 4; var20++) {
            double[] var21 = var19[var20];
            double[] var22 = var19[(var20 + 1) % 4];
            thickSeg(
               var0,
               var1,
               var2,
               new double[]{var21[0], var18, var21[1]},
               new double[]{var22[0], var18, var22[1]},
               var6,
               var7,
               var8,
               Math.min(1.0F, var5 * 0.9F),
               0.0405
            );
            marker(var0, var1, new double[]{var21[0], var18 - 0.04, var21[1]}, var6, var7, var8, Math.min(1.0F, var5));
         }
      }
   }

   private static void pathShape(
      VertexConsumer var0, Matrix4f var1, Vec3 var2, List<double[]> var3, float var4, float var5, float var6, float var7, boolean var8, double var9
   ) {
      SelectionVisuals.drawPath(var0, var1, var2, var3, var4, var5, var6, var7, var8, var9);
   }

   private static void ribbon(VertexConsumer var0, Matrix4f var1, Vec3 var2, List<double[]> var3, double var4, float var6, float var7, float var8, float var9) {
      int var10 = var3.size();
      if (var10 >= 2 && !(var4 <= 0.0)) {
         double[] var11 = new double[var10];
         double[] var12 = new double[var10];

         for (int var13 = 0; var13 + 1 < var10; var13++) {
            double var14 = ((double[])var3.get(var13 + 1))[0] - ((double[])var3.get(var13))[0];
            double var16 = ((double[])var3.get(var13 + 1))[2] - ((double[])var3.get(var13))[2];
            double var18 = Math.sqrt(var14 * var14 + var16 * var16);
            if (var18 < 1.0E-9) {
               var14 = 1.0;
               var16 = 0.0;
               var18 = 1.0;
            }

            var11[var13] = var14 / var18;
            var12[var13] = var16 / var18;
         }

         boolean var39 = var10 >= 3
            && Math.abs(((double[])var3.get(0))[0] - ((double[])var3.get(var10 - 1))[0]) < 0.05
            && Math.abs(((double[])var3.get(0))[2] - ((double[])var3.get(var10 - 1))[2]) < 0.05;
         double[] var40 = new double[var10];
         double[] var15 = new double[var10];

         for (int var41 = 0; var41 < var10; var41++) {
            int var17;
            int var45;
            if (var41 == 0) {
               var17 = var39 ? var10 - 2 : -1;
               var45 = 0;
            } else if (var41 == var10 - 1) {
               var17 = var10 - 2;
               var45 = var39 ? 0 : -1;
            } else {
               var17 = var41 - 1;
               var45 = var41;
            }

            if (var17 < 0) {
               var40[var41] = -var12[0];
               var15[var41] = var11[0];
            } else if (var45 < 0) {
               var40[var41] = -var12[var10 - 2];
               var15[var41] = var11[var10 - 2];
            } else {
               double var19 = -var12[var17];
               double var21 = var11[var17];
               double var23 = -var12[var45];
               double var25 = var11[var45];
               double var27 = var19 + var23;
               double var29 = var21 + var25;
               double var31 = Math.sqrt(var27 * var27 + var29 * var29);
               if (var31 < 1.0E-6) {
                  var40[var41] = var19;
                  var15[var41] = var21;
               } else {
                  var27 /= var31;
                  var29 /= var31;
                  double var33 = var11[var17] * var11[var45] + var12[var17] * var12[var45];
                  double var35 = Math.sqrt(Math.max(0.05, (1.0 + var33) / 2.0));
                  double var37 = Math.min(2.2, 1.0 / Math.max(0.45, var35));
                  var40[var41] = var27 * var37;
                  var15[var41] = var29 * var37;
               }
            }
         }

         for (int var42 = 0; var42 + 1 < var10; var42++) {
            float var44 = (float)(Math.min(((double[])var3.get(var42))[1], ((double[])var3.get(var42 + 1))[1]) + 0.05);
            double var46 = ((double[])var3.get(var42))[0] + var40[var42] * var4;
            double var20 = ((double[])var3.get(var42))[2] + var15[var42] * var4;
            double var22 = ((double[])var3.get(var42 + 1))[0] + var40[var42 + 1] * var4;
            double var24 = ((double[])var3.get(var42 + 1))[2] + var15[var42 + 1] * var4;
            quad(
               var0,
               var1,
               (float)var46,
               var44,
               (float)var20,
               (float)(((double[])var3.get(var42))[0] - var40[var42] * var4),
               var44,
               (float)(((double[])var3.get(var42))[2] - var15[var42] * var4),
               (float)(((double[])var3.get(var42 + 1))[0] - var40[var42 + 1] * var4),
               var44,
               (float)(((double[])var3.get(var42 + 1))[2] - var15[var42 + 1] * var4),
               (float)var22,
               var44,
               (float)var24,
               var6,
               var7,
               var8,
               var9
            );
         }

         if (!var39) {
            double var43 = Math.atan2(-var12[0], -var11[0]);
            fan(
               var0,
               var1,
               (double[])var3.get(0),
               var43 - (Math.PI / 2),
               var43 + (Math.PI / 2),
               var4,
               (float)(((double[])var3.get(0))[1] + 0.05),
               var6,
               var7,
               var8,
               var9
            );
            double var47 = Math.atan2(var12[var10 - 2], var11[var10 - 2]);
            fan(
               var0,
               var1,
               (double[])var3.get(var10 - 1),
               var47 - (Math.PI / 2),
               var47 + (Math.PI / 2),
               var4,
               (float)(((double[])var3.get(var10 - 1))[1] + 0.05),
               var6,
               var7,
               var8,
               var9
            );
         }
      }
   }

   private static void sweep(
      VertexConsumer var0,
      Matrix4f var1,
      double var2,
      double var4,
      float var6,
      double var7,
      double var9,
      double var11,
      float var13,
      float var14,
      float var15,
      float var16
   ) {
      double var17 = var9 - var7;

      while (var17 > Math.PI) {
         var17 -= Math.PI * 2;
      }

      while (var17 < -Math.PI) {
         var17 += Math.PI * 2;
      }

      if (!(Math.abs(var17) < 1.0E-4)) {
         int var19 = Math.max(1, (int)Math.ceil(Math.abs(var17) / (Math.PI / 12)));

         for (int var20 = 0; var20 < var19; var20++) {
            double var21 = var7 + var17 * var20 / var19;
            double var23 = var7 + var17 * (var20 + 1) / var19;
            float var25 = (float)(var2 + Math.cos(var21) * var11);
            float var26 = (float)(var4 + Math.sin(var21) * var11);
            float var27 = (float)(var2 + Math.cos(var23) * var11);
            float var28 = (float)(var4 + Math.sin(var23) * var11);
            quad(var0, var1, (float)var2, var6, (float)var4, var25, var6, var26, var27, var6, var28, var27, var6, var28, var13, var14, var15, var16);
         }
      }
   }

   private static void fan(
      VertexConsumer var0, Matrix4f var1, double[] var2, double var3, double var5, double var7, float var9, float var10, float var11, float var12, float var13
   ) {
      int var14 = Math.max(1, (int)Math.ceil(Math.abs(var5 - var3) / (Math.PI / 10)));
      float var15 = (float)var2[0];
      float var16 = (float)var2[2];

      for (int var17 = 0; var17 < var14; var17++) {
         double var18 = var3 + (var5 - var3) * var17 / var14;
         double var20 = var3 + (var5 - var3) * (var17 + 1) / var14;
         float var22 = (float)(var2[0] + Math.cos(var18) * var7);
         float var23 = (float)(var2[2] + Math.sin(var18) * var7);
         float var24 = (float)(var2[0] + Math.cos(var20) * var7);
         float var25 = (float)(var2[2] + Math.sin(var20) * var7);
         quad(var0, var1, var15, var9, var16, var22, var9, var23, var24, var9, var25, var24, var9, var25, var10, var11, var12, var13);
      }
   }

   private static void edge(
      VertexConsumer var0,
      Matrix4f var1,
      Vec3 var2,
      double var3,
      double var5,
      double var7,
      double var9,
      double var11,
      double var13,
      float var15,
      float var16,
      float var17,
      float var18
   ) {
      thickSeg(var0, var1, var2, new double[]{var3, var5, var7}, new double[]{var9, var11, var13}, var15, var16, var17, var18, 0.045);
   }

   private static void wall(
      VertexConsumer var0,
      Matrix4f var1,
      double var2,
      double var4,
      double var6,
      double var8,
      double var10,
      double var12,
      double var14,
      float var16,
      float var17,
      float var18,
      float var19
   ) {
      quad(
         var0,
         var1,
         (float)var2,
         (float)var4,
         (float)var6,
         (float)var8,
         (float)var10,
         (float)var12,
         (float)var8,
         (float)var14,
         (float)var12,
         (float)var2,
         (float)var14,
         (float)var6,
         var16,
         var17,
         var18,
         var19
      );
   }

   private static double[] lift(double[] var0) {
      return new double[]{var0[0], var0[1] + 0.25, var0[2]};
   }

   public static void marker(VertexConsumer var0, Matrix4f var1, double[] var2, float var3, float var4, float var5, float var6) {
      double var7 = 0.2;
      float var9 = (float)(var2[1] + 0.1);
      fan(var0, var1, var2, 0.0, Math.PI * 2, var7, var9, var3, var4, var5, Math.min(1.0F, var6));
      fan(var0, var1, var2, 0.0, Math.PI * 2, var7 * 0.55, (float)(var9 + 0.02), var3, var4, var5, Math.min(1.0F, var6));
   }

   public static void thickSeg(
      VertexConsumer var0, Matrix4f var1, Vec3 var2, double[] var3, double[] var4, float var5, float var6, float var7, float var8, double var9
   ) {
      double var11 = var4[0] - var3[0];
      double var13 = var4[1] - var3[1];
      double var15 = var4[2] - var3[2];
      double var17 = Math.sqrt(var11 * var11 + var13 * var13 + var15 * var15);
      if (!(var17 < 1.0E-6)) {
         double var19 = (var3[0] + var4[0]) * 0.5 - var2.x;
         double var21 = (var3[1] + var4[1]) * 0.5 - var2.y;
         double var23 = (var3[2] + var4[2]) * 0.5 - var2.z;
         double var25 = Math.sqrt(var19 * var19 + var21 * var21 + var23 * var23);
         if (!(var25 < 1.0E-6)) {
            var19 /= var25;
            var21 /= var25;
            var23 /= var25;
            double var27 = var13 * var23 - var15 * var21;
            double var29 = var15 * var19 - var11 * var23;
            double var31 = var11 * var21 - var13 * var19;
            double var33 = Math.sqrt(var27 * var27 + var29 * var29 + var31 * var31);
            if (!(var33 < 1.0E-6)) {
               var27 = var27 / var33 * var9;
               var29 = var29 / var33 * var9;
               var31 = var31 / var33 * var9;
               quad(
                  var0,
                  var1,
                  (float)(var3[0] - var27),
                  (float)(var3[1] - var29),
                  (float)(var3[2] - var31),
                  (float)(var4[0] - var27),
                  (float)(var4[1] - var29),
                  (float)(var4[2] - var31),
                  (float)(var4[0] + var27),
                  (float)(var4[1] + var29),
                  (float)(var4[2] + var31),
                  (float)(var3[0] + var27),
                  (float)(var3[1] + var29),
                  (float)(var3[2] + var31),
                  var5,
                  var6,
                  var7,
                  var8
               );
            }
         }
      }
   }

   public static void quad(
      VertexConsumer var0,
      Matrix4f var1,
      float var2,
      float var3,
      float var4,
      float var5,
      float var6,
      float var7,
      float var8,
      float var9,
      float var10,
      float var11,
      float var12,
      float var13,
      float var14,
      float var15,
      float var16,
      float var17
   ) {
      var0.vertex(var1, var2, var3, var4).color(var14, var15, var16, var17).endVertex();
      var0.vertex(var1, var5, var6, var7).color(var14, var15, var16, var17).endVertex();
      var0.vertex(var1, var8, var9, var10).color(var14, var15, var16, var17).endVertex();
      var0.vertex(var1, var11, var12, var13).color(var14, var15, var16, var17).endVertex();
   }
}
