package dev.bustling;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.InputEvent.InteractionKeyMappingTriggered;
import org.joml.Matrix4f;

public final class PolygonTool {
   private static Object draftWorld;
   private static final Map<CrowdData.Emitter, List<int[]>> TRIANGLES = new WeakHashMap<>();

   private PolygonTool() {
   }

   private static List<double[]> draft() {
      ClientLevel var0 = Minecraft.getInstance().level;
      if (draftWorld != var0) {
         SelectionTool.areaPoints().clear();
         SelectionTool.activePath = null;
         TRIANGLES.clear();
         draftWorld = var0;
      }

      return SelectionTool.areaPoints();
   }

   private static void message(String var0) {
      ToolHud.notify(var0);
   }

   public static boolean keepPrivatePath() {
      return SelectionTool.activePath != null && SelectionTool.activePath.path != null && SelectionTool.activePath.path.size() < 2;
   }

   public static boolean onUse(InteractionKeyMappingTriggered var0) {
      Minecraft var1 = Minecraft.getInstance();
      if (!var0.isUseItem() || var1.screen != null || var1.player == null || !ToolItems.isRegion(var1.player.getMainHandItem())) {
         return false;
      } else if (ToolConfig.mode != ToolConfig.Mode.AREA && ToolConfig.mode != ToolConfig.Mode.PATH) {
         return false;
      } else if (var0.getHand() == InteractionHand.OFF_HAND) {
         var0.setCanceled(true);
         var0.setSwingHand(false);
         return true;
      } else {
         boolean var2 = ToolConfig.mode == ToolConfig.Mode.AREA ? !draft().isEmpty() : SelectionTool.activePath != null || Screen.hasAltDown();
         if (var2 && closeOrOptions(var1.player)) {
            var0.setCanceled(true);
            var0.setSwingHand(false);
            return true;
         } else {
            return false;
         }
      }
   }

   public static boolean addPoint(Vec3 var0) {
      if (ToolConfig.mode == ToolConfig.Mode.PATH) {
         return pathPoint(var0);
      } else if (ToolConfig.mode != ToolConfig.Mode.AREA) {
         return false;
      } else {
         List var1 = draft();
         if (var1.size() >= 3 && Math.hypot(var0.x - ((double[])var1.get(0))[0], var0.z - ((double[])var1.get(0))[2]) < 0.2) {
            commitArea();
            return true;
         } else if (var1.size() >= 64) {
            message(Texts.tr("notice.max_points"));
            return true;
         } else {
            for (double[] var2 : (List<double[]>)var1) {
               if (Math.hypot(var0.x - var2[0], var0.z - var2[2]) < 0.1) {
                  message(Texts.tr("notice.vertex_duplicate"));
                  return true;
               }
            }

            var1.add(new double[]{var0.x, var0.y, var0.z});
            WandLaser.placed(var0, ToolConfig.Mode.AREA);
            ToolSounds.place(var1.size());
            message(Texts.tr("notice.vertex_count", var1.size()));
            ToolUi.flash();
            return true;
         }
      }
   }

   private static boolean pathPoint(Vec3 var0) {
      return PathContinuation.place(var0);
   }

   public static boolean closeOrOptions(Player var0) {
      if (ToolConfig.mode != ToolConfig.Mode.PATH) {
         if (ToolConfig.mode != ToolConfig.Mode.AREA) {
            return false;
         } else {
            List var3 = draft();
            if (var3.isEmpty()) {
               return false;
            } else if (Screen.hasAltDown()) {
               var3.remove(var3.size() - 1);
               ToolSounds.remove();
               message(Texts.tr("notice.vertices_left", var3.size()));
               return true;
            } else if (var3.size() == 1) {
               var3.clear();
               ToolSounds.remove();
               message(Texts.tr("notice.area_cancelled"));
               return true;
            } else if (var3.size() < 3) {
               message(Texts.tr("notice.area_minimum"));
               return true;
            } else {
               commitArea();
               return true;
            }
         }
      } else {
         CrowdData.Emitter var1 = SelectionTool.activePath;
         if (Screen.hasAltDown()) {
            if (var1 != null && var1.path != null && !var1.path.isEmpty()) {
               var1.path.remove(var1.path.size() - 1);
               int var2 = var1.path.size();
               if (var2 <= 1) {
                  CrowdData.EMITTERS.remove(var1);
               }

               if (var2 == 0) {
                  SelectionTool.activePath = null;
               } else {
                  var1.applyDensity();
               }

               CrowdData.save();
               ToolSounds.remove();
               message(Texts.tr("notice.points_left", var2));
               ToolUi.flash();
               return true;
            } else {
               message(Texts.tr("notice.undo_empty"));
               return true;
            }
         } else if (var1 == null) {
            return false;
         } else {
            if (var1.path != null && var1.path.size() >= 2) {
               SelectionTool.endPathWithFeedback();
               ToolSounds.commit();
               message(Texts.tr("notice.strip_created"));
            } else {
               CrowdData.EMITTERS.remove(var1);
               SelectionTool.activePath = null;
               CrowdData.save();
               ToolSounds.remove();
               message(Texts.tr("notice.path_cancelled"));
            }

            return true;
         }
      }
   }

   private static void commitArea() {
      AreaPlacement.commit(draft());
   }

   public static List<double[]> legacyPreviewPoints() {
      return List.of();
   }

   public static void drawDraft(VertexConsumer var0, Matrix4f var1, Vec3 var2, double[] var3) {
      AreaPlacement.drawDraft(var0, var1, var2, var3);
   }

   private static double[] lift(double[] var0) {
      return new double[]{var0[0], var0[1] + 0.06, var0[2]};
   }

   public static boolean drawRegion(
      VertexConsumer var0, Matrix4f var1, Vec3 var2, double[] var3, double[] var4, float var5, float var6, float var7, float var8, boolean var9
   ) {
      for (CrowdData.Emitter var10 : CrowdData.EMITTERS) {
         if (var10.a == var3 && var10.b == var4) {
            if (DiffuserData.isDiffuser(var10)) {
               return true;
            }

            if (NodeTool.hasPolygon(var10)) {
               List var12 = NodeTool.previewPolygon(var10);

               for (int var13 = 0; var13 < var12.size(); var13++) {
                  SelectionRenderer.thickSeg(
                     var0,
                     var1,
                     var2,
                     lift((double[])var12.get(var13)),
                     lift((double[])var12.get((var13 + 1) % var12.size())),
                     var6,
                     var7,
                     var8,
                     var5,
                     var9 ? 0.075 : 0.045
                  );
                  NodeTool.markControl(var0, var1, (double[])var12.get(var13), var6, var7, var8, var5, var12);
               }

               for (int[] var19 : (List<int[]>)NodeTool.triangles(TRIANGLES, var10, var1x -> triangulate(var12))) {
                  double[] var15 = (double[])var12.get(var19[0]);
                  double[] var16 = (double[])var12.get(var19[1]);
                  double[] var17 = (double[])var12.get(var19[2]);
                  float var18 = (float)(var3[1] + 0.04);
                  SelectionRenderer.quad(
                     var0,
                     var1,
                     (float)var15[0],
                     LayoutSurface.renderHeight(var15),
                     (float)var15[2],
                     (float)var16[0],
                     LayoutSurface.renderHeight(var16),
                     (float)var16[2],
                     (float)var17[0],
                     LayoutSurface.renderHeight(var17),
                     (float)var17[2],
                     (float)var17[0],
                     LayoutSurface.renderHeight(var17),
                     (float)var17[2],
                     var6,
                     var7,
                     var8,
                     Math.min(1.0F, var5 * 0.3F)
                  );
               }

               return true;
            }
         }
      }

      return false;
   }

   public static CrowdData.Emitter pickAt(double[] var0) {
      for (CrowdData.Emitter var1 : CrowdData.EMITTERS) {
         if (var1.enabled && !DiffuserData.isDiffuser(var1)) {
            double var3 = var1.isLine() && var1.path != null && !var1.path.isEmpty() ? var1.path.get(0)[1] : Math.min(var1.a[1], var1.b[1]);
            if (Math.abs(var0[1] - var3) < 6.0 && CrowdBounds.inside(var1, var0[0], var0[2], 0.0)) {
               return var1;
            }
         }
      }

      return null;
   }

   public static double distance(CrowdData.Emitter var0, Vec3 var1) {
      double var2 = CrowdBounds.point(NodeGeometry.polygon(var0), var1.x, var1.z) ? 0.0 : CrowdBounds.edgeDistance(NodeGeometry.polygon(var0), var1.x, var1.z);
      double var4 = var0.a[1];
      double var6 = Math.max(0.0, Math.max(var4 - var1.y, var1.y - (var4 + Math.max(0.5, var0.size))));
      return Math.hypot(var2, var6);
   }

   private static double cross(double[] var0, double[] var1, double[] var2) {
      return (var1[0] - var0[0]) * (var2[2] - var0[2]) - (var1[2] - var0[2]) * (var2[0] - var0[0]);
   }

   private static boolean triangle(double[] var0, double[] var1, double[] var2, double[] var3, double var4) {
      return cross(var0, var1, var3) * var4 >= -1.0E-9 && cross(var1, var2, var3) * var4 >= -1.0E-9 && cross(var2, var0, var3) * var4 >= -1.0E-9;
   }

   public static List<int[]> triangulate(List<double[]> var0) {
      ArrayList var1 = new ArrayList();
      ArrayList var2 = new ArrayList();
      double var3 = 0.0;

      for (int var5 = 0; var5 < var0.size(); var5++) {
         var2.add(var5);
         double[] var6 = (double[])var0.get(var5);
         double[] var7 = (double[])var0.get((var5 + 1) % var0.size());
         var3 += var6[0] * var7[2] - var7[0] * var6[2];
      }

      double var15 = var3 >= 0.0 ? 1 : -1;

      while (var2.size() > 3) {
         boolean var16 = false;

         for (int var8 = 0; var8 < var2.size(); var8++) {
            int var9 = (Integer)var2.get((var8 + var2.size() - 1) % var2.size());
            int var10 = (Integer)var2.get(var8);
            int var11 = (Integer)var2.get((var8 + 1) % var2.size());
            if (!(cross((double[])var0.get(var9), (double[])var0.get(var10), (double[])var0.get(var11)) * var15 <= 1.0E-9)) {
               boolean var12 = false;

               for (int var13 : (List<Integer>)var2) {
                  if (var13 != var9
                     && var13 != var10
                     && var13 != var11
                     && triangle((double[])var0.get(var9), (double[])var0.get(var10), (double[])var0.get(var11), (double[])var0.get(var13), var15)) {
                     var12 = true;
                     break;
                  }
               }

               if (!var12) {
                  var1.add(new int[]{var9, var10, var11});
                  var2.remove(var8);
                  var16 = true;
                  break;
               }
            }
         }

         if (!var16) {
            return List.of();
         }
      }

      if (var2.size() == 3) {
         var1.add(new int[]{(Integer)var2.get(0), (Integer)var2.get(1), (Integer)var2.get(2)});
      }

      return var1;
   }
}
