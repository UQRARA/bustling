package dev.bustling;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent.Stage;
import org.joml.Matrix4f;

public final class DiffuserClient {
   private static final int SEGMENTS = 72;
   private static final double[] X = new double[73];
   private static final double[] Z = new double[73];

   static {
      for (int var0 = 0; var0 <= 72; var0++) {
         double var1 = var0 * Math.PI * 2.0 / 72.0;
         X[var0] = Math.cos(var1);
         Z[var0] = Math.sin(var1);
      }
   }

   private DiffuserClient() {
   }

   public static boolean openTarget(Player var0) {
      Minecraft var1 = Minecraft.getInstance();
      if (var0 != null && var1.level != null && WorldHooks.openDiffuser != null && ToolItems.isObject(var0.getMainHandItem())) {
         String var2 = var1.level.dimension().location().toString();
         Vec3 var3 = var0.getEyePosition();
         Vec3 var4 = var0.getViewVector(1.0F);
         Vec3 var5 = ClientOnly.raycast(var0, 70.0);
         CrowdData.Emitter var6 = target(var2, var3, var4, var5);
         if (var6 == null) {
            return false;
         } else {
            EditTool.selectMode = false;
            EditTool.groundMode = false;
            WorldHooks.openDiffuser.accept(var6.id);
            return true;
         }
      } else {
         return false;
      }
   }

   public static boolean openEditTarget(Player var0) {
      Minecraft var1 = Minecraft.getInstance();
      if (var0 != null && var1.level != null && ToolItems.isObject(var0.getMainHandItem())) {
         String var2 = var1.level.dimension().location().toString();
         CrowdData.Emitter var3 = target(var2, var0.getEyePosition(), var0.getViewVector(1.0F), ClientOnly.raycast(var0, 70.0));
         if (var3 == null) {
            return false;
         } else {
            EditTool.selectDiffuser(var3);
            EditTool.selectMode = false;
            EditTool.groundMode = false;
            var1.setScreen(new EditScreen());
            return true;
         }
      } else {
         return false;
      }
   }

   static CrowdData.Emitter target(String var0, Vec3 var1, Vec3 var2, Vec3 var3) {
      ClientLevel var4 = Minecraft.getInstance().level;
      Vec3 var5 = SablePlots.project(var4, var3);
      CrowdData.Emitter var6 = null;
      double var7 = Double.POSITIVE_INFINITY;
      double var9 = Double.POSITIVE_INFINITY;
      double var11 = var5 == null ? 70.0 : Math.min(70.0, var5.subtract(var1).dot(var2) + 0.75);

      for (CrowdData.Emitter var13 : CrowdData.EMITTERS) {
         if (DiffuserData.isDiffuser(var13) && LayoutFilter.shows(var13) && var0.equals(var13.dim) && var13.a != null && var13.a.length == 3) {
            SablePlots.Frame var15 = SablePlots.frame(var4, var13, true);
            if (var13.subLevel == null || var15 != null) {
               double var16 = var13.a[0];
               double var18 = var13.a[1];
               double var20 = var13.a[2];
               if (var3 != null && var3.x == var16 && var3.z == var20 && var3.y >= var18 - 1.0 && var3.y <= var18 + 0.001) {
                  return var13;
               }

               Vec3 var22 = var15 == null ? var1 : var15.toPlot(var1);
               Vec3 var23 = var15 == null ? var2 : var15.toPlotDirection(var2);
               if ((var13.enabled || Boolean.TRUE.equals(var13.redstoneControlled)) && !(Math.abs(var23.y) < 1.0E-6)) {
                  double var24 = (var18 - 0.96 - var22.y) / var23.y;
                  if (!(var24 < 0.0) && !(var24 > var11) && !(var24 > var7 + 1.0E-6)) {
                     double var26 = Math.hypot(var22.x + var24 * var23.x - var16, var22.z + var24 * var23.z - var20);
                     if (!(var26 > var13.diffuserRadius) && (!(Math.abs(var24 - var7) <= 1.0E-6) || !(var26 >= var9))) {
                        var6 = var13;
                        var7 = var24;
                        var9 = var26;
                     }
                  }
               }
            }
         }
      }

      return var6;
   }

   public static void draw(RenderLevelStageEvent var0) {
      if (var0.getStage() == Stage.AFTER_TRANSLUCENT_BLOCKS) {
         Minecraft var1 = Minecraft.getInstance();
         if (var1.level != null && var1.player != null && ToolAim.holdingTool() && RenderPolicy.allowToolRender()) {
            String var2 = var1.level.dimension().location().toString();
            boolean var3 = ToolItems.isRegion(var1.player.getMainHandItem());
            boolean var4 = var3 && ToolConfig.mode == ToolConfig.Mode.DELETE;
            CrowdData.Emitter var5 = null;
            if (ToolItems.isObject(var1.player.getMainHandItem()) || ToolItems.isCopy(var1.player.getMainHandItem()) || var4) {
               var5 = ToolAim.fixedSelectionMode() ? EditTool.selected() : ToolAim.current(var1).diffuser();
            }

            DiffuserClient.Ring var6 = var4 ? DiffuserClient.Ring.DELETE : DiffuserClient.Ring.TARGET;
            Vec3 var7 = var0.getCamera().getPosition();
            PoseStack var8 = var0.getPoseStack();
            BufferSource var9 = var1.renderBuffers().bufferSource();
            RenderType var10 = OverlayQuads.layer();
            VertexConsumer var11 = null;
            Matrix4f var12 = null;

            try {
               for (CrowdData.Emitter var13 : CrowdData.EMITTERS) {
                  if ((var13 == var5 || var13.enabled || Boolean.TRUE.equals(var13.redstoneControlled))
                     && DiffuserData.isDiffuser(var13)
                     && LayoutFilter.shows(var13)
                     && var2.equals(var13.dim)
                     && var13.a != null
                     && var13.a.length == 3) {
                     double var15 = var13.a[0];
                     double var17 = var13.a[1] - 0.96;
                     double var19 = var13.a[2];
                     double var21 = var13.diffuserRadius;
                     SablePlots.Frame var23 = SablePlots.frame(var1.level, var13, true);
                     if (var13.subLevel == null || var23 != null) {
                        Vec3 var24 = var23 == null ? var7 : var23.toPlot(var7);
                        if (!(Math.abs(var24.y - var17) > 48.0) && !(Math.hypot(var24.x - var15, var24.z - var19) > var21 + 24.0)) {
                           if (var11 == null) {
                              var11 = var9.getBuffer(var10);
                              var8.pushPose();
                              var8.translate(-var7.x, -var7.y, -var7.z);
                              var12 = var8.last().pose();
                           }

                           circle(var11, var12, var7, var15, var17, var19, var21, var13 == var5 ? var6 : DiffuserClient.Ring.IDLE, var23);
                        }
                     }
                  }
               }
            } finally {
               if (var11 != null) {
                  var8.popPose();
                  var9.endBatch(var10);
               }
            }
         }
      }
   }

   private static void circle(
      VertexConsumer var0, Matrix4f var1, Vec3 var2, double var3, double var5, double var7, double var9, DiffuserClient.Ring var11, SablePlots.Frame var12
   ) {
      double[] var13 = new double[3];
      double[] var14 = new double[3];
      double[] var15 = new double[3];
      project(var12, var13, var3, var5, var7);
      project(var12, var14, var3 + var9, var5, var7);

      for (int var16 = 1; var16 <= 72; var16++) {
         project(var12, var15, var3 + var9 * X[var16], var5, var7 + var9 * Z[var16]);
         SelectionRenderer.quad(
            var0,
            var1,
            (float)var13[0],
            (float)var13[1],
            (float)var13[2],
            (float)var15[0],
            (float)var15[1],
            (float)var15[2],
            (float)var14[0],
            (float)var14[1],
            (float)var14[2],
            (float)var14[0],
            (float)var14[1],
            (float)var14[2],
            var11.red,
            var11.green,
            var11.blue,
            var11.fill
         );
         SelectionRenderer.thickSeg(var0, var1, var2, var14, var15, var11.red, var11.green, var11.blue, var11.outline, var11.width);
         double[] var17 = var14;
         var14 = var15;
         var15 = var17;
      }

      project(var12, var13, var3, var5 + 0.46, var7);
      SelectionRenderer.thickSeg(var0, var1, var2, var13, var14, var11.red, var11.green, var11.blue, var11.outline, var11.width);
   }

   private static void project(SablePlots.Frame var0, double[] var1, double var2, double var4, double var6) {
      Vec3 var8 = var0 == null ? null : var0.toWorld(new Vec3(var2, var4, var6));
      var1[0] = var8 == null ? var2 : var8.x;
      var1[1] = var8 == null ? var4 : var8.y;
      var1[2] = var8 == null ? var6 : var8.z;
   }

   private static enum Ring {
      IDLE(0.72F, 0.37F, 0.98F, 0.12F, 0.8F, 0.042),
      TARGET(0.35F, 1.0F, 0.45F, 0.27F, 1.0F, 0.075),
      DELETE(1.0F, 0.26F, 0.22F, 0.23F, 1.0F, 0.075);

      final float red;
      final float green;
      final float blue;
      final float fill;
      final float outline;
      final double width;

      private Ring(float var3, float var4, float var5, float var6, float var7, double var8) {
         this.red = var3;
         this.green = var4;
         this.blue = var5;
         this.fill = var6;
         this.outline = var7;
         this.width = var8;
      }
   }
}
