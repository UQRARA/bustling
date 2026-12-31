package dev.bustling;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.InputEvent.Key;
import org.joml.Matrix4f;

final class AreaPlacement {
   private AreaPlacement() {
   }

   static void key(Key var0) {
      if (var0.getAction() == 1 && var0.getKey() == 259) {
         Minecraft var1 = Minecraft.getInstance();
         if (var1.screen == null && var1.player != null && var1.level != null) {
            if (ToolItems.isRegion(var1.player.getMainHandItem()) && ToolConfig.mode == ToolConfig.Mode.AREA) {
               ToolConfig.invertedArea = !ToolConfig.invertedArea;
               ToolConfig.save();
               ToolSounds.invertedMode(ToolConfig.invertedArea);
               ToolHud.flash();
               ToolHud.notify(Texts.tr(ToolConfig.invertedArea ? "notice.inverted_on" : "notice.inverted_off"));
            }
         }
      }
   }

   static void commit(List<double[]> var0) {
      if (!CrowdBounds.validPolygon(var0)) {
         ToolHud.notify(Texts.tr("notice.invalid_polygon"));
      } else {
         CrowdData.Emitter var1 = new CrowdData.Emitter("polygon-" + UUID.randomUUID().toString().substring(0, 8), "region");
         var1.polygon = var0.stream().map(var0x -> (double[])var0x.clone()).toList();
         LayoutSurface.bounds(var1);
         if (ToolConfig.invertedArea) {
            applyInvertedDefaults(var1);
         } else {
            SelectionTool.applyToolSettings(var1);
            var1.stepHeight = PathSettings.get();
            var1.applyDensity();
         }

         if (!PlannerLayout.validGeometry(var1)) {
            ToolHud.notify(Texts.tr("notice.area_too_narrow"));
         } else {
            CrowdData.EMITTERS.add(var1);
            CrowdData.save();
            ToolSounds.commit();
            var0.clear();
            ToolUi.flash();
            ToolHud.notify(ToolConfig.invertedArea ? Texts.tr("notice.inverted_area_created") : Texts.tr("notice.area_created", var1.count));
         }
      }
   }

   static void applyInvertedDefaults(CrowdData.Emitter var0) {
      var0.inverted = Boolean.TRUE;
      var0.enabled = true;
      var0.count = 0;
      var0.density = 0;
      var0.ground = false;
      var0.stepHeight = 0.0;
      var0.appearance = null;
      var0.mobs = List.of();
      var0.skins = List.of();
      var0.groundBlocks = List.of();
      var0.teams = List.of();
      var0.equipment = null;
   }

   static void setInverted(CrowdData.Emitter var0, boolean var1) {
      if (var0 != null && !var0.isLine() && !NodeGeometry.openBoundary(var0)) {
         if (var1) {
            applyInvertedDefaults(var0);
         } else {
            var0.inverted = null;
            SelectionTool.applyToolSettings(var0);
            var0.stepHeight = PathSettings.get();
            var0.applyDensity();
         }
      }
   }

   static void drawDraft(VertexConsumer var0, Matrix4f var1, Vec3 var2, double[] var3) {
      LocalPlayer var4 = Minecraft.getInstance().player;
      if (ToolConfig.mode == ToolConfig.Mode.AREA && var4 != null && ToolItems.isRegion(var4.getMainHandItem())) {
         List<double[]> var5 = SelectionTool.areaPoints();
         if (!var5.isEmpty()) {
            double[] var6 = null;

            for (double[] var7 : var5) {
               SelectionRenderer.marker(var0, var1, var7, 0.3F, 0.85F, 1.0F, 1.0F);
               if (var6 != null) {
                  draftEdge(var0, var1, var2, var6, var7, 1.0F, 0.045);
               }

               var6 = var7;
            }

            if (var5.size() >= 3) {
               draftEdge(var0, var1, var2, var6, (double[])Compat1201.first(var5), 0.4F, 0.025);
               if (ToolConfig.invertedArea) {
                  double var11 = 0.0;

                  for (double[] var9 : var5) {
                     var11 += var9[1];
                  }

                  var11 /= var5.size();

                  for (double[] var13 : (List<double[]>)InvertedZones.diagonalStripesXZ(var5, 0.9)) {
                     SelectionRenderer.thickSeg(
                        var0,
                        var1,
                        var2,
                        new double[]{var13[0], var11 + 0.06, var13[1]},
                        new double[]{var13[2], var11 + 0.06, var13[3]},
                        0.3F,
                        0.85F,
                        1.0F,
                        0.72F,
                        0.042
                     );
                  }
               }
            }

            if (var3 != null) {
               draftEdge(var0, var1, var2, var6, var3, 0.7F, 0.035);
            }
         }
      }
   }

   private static void draftEdge(VertexConsumer var0, Matrix4f var1, Vec3 var2, double[] var3, double[] var4, float var5, double var6) {
      SelectionRenderer.thickSeg(
         var0, var1, var2, new double[]{var3[0], var3[1] + 0.06, var3[2]}, new double[]{var4[0], var4[1] + 0.06, var4[2]}, 0.3F, 0.85F, 1.0F, var5, var6
      );
   }
}
