package dev.bustling;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

public final class SelectionTool {
   private static final List<double[]> AREA_POINTS = new ArrayList<>();
   public static CrowdData.Emitter activePath = null;
   private static long laneFailUntil = 0L;
   private static boolean wasHoldingWand = false;
   private static long hudUntilTick = -1L;
   private static long toolHudUntilTick = -1L;
   private static int uiLogs = 0;

   private SelectionTool() {
   }

   public static int density() {
      return ToolConfig.density;
   }

   public static List<double[]> areaPoints() {
      return AREA_POINTS;
   }

   public static List<double[]> pathPoints() {
      return PathContinuation.preview();
   }

   public static void endPath() {
      if (activePath != null) {
         finishPath(activePath);
      }

      activePath = null;
   }

   static List<double[]> simplifyPath(List<double[]> var0, double var1) {
      if (var0.size() <= 2) {
         return var0;
      } else {
         ArrayList var3 = new ArrayList();
         var3.add((double[])var0.get(0));

         for (int var4 = 1; var4 + 1 < var0.size(); var4++) {
            double[] var5 = (double[])var3.get(var3.size() - 1);
            double[] var6 = (double[])var0.get(var4);
            double[] var7 = (double[])var0.get(var4 + 1);
            double var8 = var7[0] - var5[0];
            double var10 = var7[2] - var5[2];
            double var12 = Math.hypot(var8, var10);
            double var14 = var12 < 1.0E-6 ? 0.0 : Math.abs((var6[0] - var5[0]) * (var7[2] - var5[2]) - (var6[2] - var5[2]) * (var7[0] - var5[0])) / var12;
            if (var14 > var1) {
               var3.add(var6);
            }
         }

         var3.add((double[])var0.get(var0.size() - 1));
         return var3;
      }
   }

   public static boolean retopo(CrowdData.Emitter var0) {
      if (var0 != null && var0.isLine() && var0.path != null && var0.path.size() >= 2) {
         var0.applyDensity();
         CrowdData.save();
         return true;
      } else {
         laneFailUntil = System.currentTimeMillis() + 5000L;
         return false;
      }
   }

   private static void finishPath(CrowdData.Emitter var0) {
      PathContinuation.finish(var0);
   }

   public static void endPathWithFeedback() {
      if (activePath != null) {
         CrowdData.Emitter var0 = activePath;
         activePath = null;
         finishPath(var0);
         Minecraft var1 = Minecraft.getInstance();
      }
   }

   public static void noteStateChanged() {
      Minecraft var0 = Minecraft.getInstance();
      if (var0.level != null) {
         toolHudUntilTick = var0.level.getGameTime() + 60L;
      }
   }

   public static void onTick() {
      if (WorldSystem.enabled) {
         Minecraft var1 = Minecraft.getInstance();
         if (var1.player != null && var1.level != null) {
            boolean var2 = ToolItems.isRegion(var1.player.getMainHandItem());
            if (var2 && !wasHoldingWand) {
               hudUntilTick = var1.level.getGameTime() + 100L;
               toolHudUntilTick = var1.level.getGameTime() + 60L;
            }

            wasHoldingWand = var2;
         }

         if (activePath != null && var1.screen instanceof PauseScreen) {
            endPathWithFeedback();
         }

         slowPlayerInCrowd(var1);
         refreshToolName(var1);
      }
   }

   private static void refreshToolName(Minecraft var0) {
      ToolNames.clearLegacyName(var0);
   }

   private static void slowPlayerInCrowd(Minecraft var0) {
      if (var0.player != null && var0.level != null && var0.screen == null) {
         Vec3 var1 = var0.player.position();
         double var2 = 0.0;

         for (CrowdData.Emitter var5 : CrowdData.EMITTERS) {
            if (NodeGeometry.activeLayout(var5) && var5.count > 0) {
               if (var5.isLine()) {
                  if (var5.path != null && var5.path.size() >= 2) {
                     double var16 = Math.max(1.0, var5.width * 0.5);

                     for (int var17 = 0; var17 + 1 < var5.path.size(); var17++) {
                        double[] var9 = var5.path.get(var17);
                        double[] var18 = var5.path.get(var17 + 1);
                        if (!(Math.abs(var1.y - var9[1]) > 4.0) && distToSegXZ(var1.x, var1.z, var9[0], var9[2], var18[0], var18[2]) <= var16) {
                           if (!var5.pushEnabled) {
                              var2 = Math.max(var2, var5.slowLevel / 3.0);
                           }
                           break;
                        }
                     }
                  }
               } else {
                  double var6 = Math.min(var5.a[0], var5.b[0]) - 1.0;
                  double var8 = Math.max(var5.a[0], var5.b[0]) + 1.0;
                  double var10 = Math.min(var5.a[2], var5.b[2]) - 1.0;
                  double var12 = Math.max(var5.a[2], var5.b[2]) + 1.0;
                  if (var1.x >= var6
                     && var1.x <= var8
                     && var1.z >= var10
                     && var1.z <= var12
                     && Math.abs(var1.y - Math.min(var5.a[1], var5.b[1])) < 6.0
                     && !var5.pushEnabled) {
                     var2 = Math.max(var2, var5.slowLevel / 3.0);
                  }
               }
            }
         }

         if (var2 > 0.05) {
            Vec3 var14 = var0.player.getDeltaMovement();
            double var15 = 1.0 - 0.45 * var2;
            var0.player.setDeltaMovement(var14.x * var15, var14.y, var14.z * var15);
         }
      }
   }

   private static double distToSegXZ(double var0, double var2, double var4, double var6, double var8, double var10) {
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

   public static void rebindAfterSync() {
      if (!PolygonTool.keepPrivatePath()) {
         if (activePath != null) {
            String var0 = activePath.id;

            for (CrowdData.Emitter var2 : CrowdData.EMITTERS) {
               if (var2.id.equals(var0)) {
                  activePath = var2;
                  return;
               }
            }

            activePath = null;
         }
      }
   }

   public static boolean hasActivePath() {
      return activePath != null;
   }

   private static boolean holdingTool(Minecraft var0) {
      if (var0.player == null) {
         return false;
      } else {
         ItemStack var1 = var0.player.getMainHandItem();
         return ToolItems.isRegion(var1) || ToolItems.isObject(var1) || ToolItems.isCopy(var1);
      }
   }

   public static void handlePoint(Vec3 var0) {
      if (!PolygonTool.addPoint(var0)) {
         Minecraft var1 = Minecraft.getInstance();
         if (var1.player != null) {
            double var2 = Math.ceil(var0.y - 1.0E-4);
            double[] var4 = new double[]{var0.x, var2, var0.z};
            if (ToolConfig.mode == ToolConfig.Mode.PATH) {
               if (activePath == null) {
                  activePath = new CrowdData.Emitter("line" + (CrowdData.EMITTERS.size() + 1), "line");
                  activePath.path = new ArrayList<>();
                  applyToolSettings(activePath);
                  CrowdData.EMITTERS.add(activePath);
               }

               if (activePath.path.size() >= 3) {
                  double[] var5 = activePath.path.get(0);
                  double var6 = var4[0] - var5[0];
                  double var8 = var4[1] - var5[1];
                  double var10 = var4[2] - var5[2];
                  if (var6 * var6 + var8 * var8 + var10 * var10 <= 6.25) {
                     activePath.path.add(new double[]{var5[0], var5[1], var5[2]});
                     activePath.applyDensity();
                     CrowdData.save();
                     endPathWithFeedback();
                     return;
                  }
               }

               activePath.path.add(var4);
               activePath.applyDensity();
               CrowdData.save();
               feedback(var1, Texts.tr("debug.path_points", activePath.path.size(), activePath.count));
            } else {
               if (AREA_POINTS.size() >= 2) {
                  AREA_POINTS.clear();
               }

               AREA_POINTS.add(var4);
               if (AREA_POINTS.size() == 2) {
                  commitArea();
               } else {
                  feedback(var1, Texts.tr("debug.first_corner"));
               }
            }
         }
      }
   }

   public static void applyToolSettings(CrowdData.Emitter var0) {
      var0.density = ToolConfig.density;
      var0.width = ToolConfig.width;
      var0.size = ToolConfig.size;
      ToolConfig.applySpeed(var0);
      var0.spacing = ToolConfig.spacing;
      var0.ground = ToolConfig.ground;
      var0.groundMin = ToolConfig.groundMin;
      var0.groundMax = ToolConfig.groundMax;
      var0.avoid = ToolConfig.avoid;

      try {
         Minecraft var1 = Minecraft.getInstance();
         if (var1.level != null) {
            var0.dim = var1.level.dimension().location().toString();
         }
      } catch (Exception var2) {
      }

      var0.pushEnabled = ToolConfig.pushEnabled;
      var0.pushRadius = ToolConfig.pushRadius;
      var0.slowLevel = ToolConfig.slowLevel;
      var0.applyDensity();
   }

   private static void commitArea() {
      double[] var0 = AREA_POINTS.get(0);
      double[] var1 = AREA_POINTS.get(1);
      CrowdData.Emitter var2 = new CrowdData.Emitter("region" + (CrowdData.EMITTERS.size() + 1), "region");
      var2.a = new double[]{Math.min(var0[0], var1[0]), Math.min(var0[1], var1[1]), Math.min(var0[2], var1[2])};
      var2.b = new double[]{Math.max(var0[0], var1[0]), Math.max(var0[1], var1[1]), Math.max(var0[2], var1[2])};
      applyToolSettings(var2);
      CrowdData.EMITTERS.add(var2);
      CrowdData.save();
      AREA_POINTS.clear();
      feedback(Minecraft.getInstance(), Texts.tr("debug.area_spawned", var2.count));
   }

   private static void quiet(Supplier<Component> var0, boolean var1) {
   }

   private static void feedback(Minecraft var0, String var1) {
   }

   public static void onRenderGui(net.minecraft.client.gui.GuiGraphics var0) {
      ToolHud.onRenderGui(var0);
   }

   private static void renderToolHud(GuiGraphics var0, Minecraft var1) {
      if (var1.level != null && var1.player != null) {
         if (var1.level.getGameTime() <= toolHudUntilTick) {
            ItemStack var2 = var1.player.getMainHandItem();
            if (ToolItems.isRegion(var2)) {
               String var3 = Texts.tr("common.region_editor");

               String var4 = Texts.tr("legacy.mode", switch (ToolConfig.mode) {
                  case AREA -> Texts.tr("common.area");
                  case PATH -> Texts.tr("common.path");
                  case DELETE -> Texts.tr("common.delete");
                  default -> throw new IllegalStateException();
               });
            } else if (ToolItems.isCopy(var2)) {
               String var6 = Texts.tr("common.copy");
               String var8 = Texts.tr("legacy.status", CopyTool.stateText());
            } else {
               if (!ToolItems.isObject(var2)) {
                  return;
               }

               CrowdData.Emitter var5 = EditTool.selected();
               String var7 = Texts.tr("common.editor");
               if (EditTool.selectMode) {
                  Texts.tr("tool.pick_legacy");
               } else if (var5 == null) {
                  Texts.tr("common.not_selected");
               } else {
                  Texts.tr("tool.selected", var5.id);
               }
            }
         }
      }
   }

   private static void renderStateHud(GuiGraphics var0, Minecraft var1) {
      if (var1.level != null && var1.player != null) {
         if (!EditTool.selectMode && !EditTool.groundMode) {
            ItemStack var2 = var1.player.getMainHandItem();
            String var3;
            String var4;
            int var5;
            if (ToolItems.isRegion(var2)) {
               switch (ToolConfig.mode) {
                  case AREA:
                     var3 = Texts.tr("tool.mode_label");
                     var4 = Texts.tr("common.area");
                     var5 = -10700545;
                     break;
                  case DELETE:
                     var3 = Texts.tr("tool.mode_label");
                     var4 = Texts.tr("common.delete");
                     var5 = -43691;
                     break;
                  default:
                     var3 = Texts.tr("tool.mode_label");
                     var4 = Texts.tr("common.path");
                     var5 = -11172;
               }
            } else if (ToolItems.isCopy(var2)) {
               var3 = Texts.tr("tool.status_label");
               var4 = CopyTool.stateText();
               var5 = CopyTool.stateColor();
            } else {
               if (!ToolItems.isObject(var2)) {
                  return;
               }

               var3 = Texts.tr("tool.selection_label");
               if (EditTool.selectMode) {
                  var4 = Texts.tr("tool.pick_add");
                  var5 = -6645094;
               } else {
                  String var6 = HoverInfo.hoveredName();
                  var4 = var6 != null ? var6 : Texts.tr("common.not_selected");
                  var5 = var6 != null && HoverInfo.hoveredSelected() ? -4165377 : -6645094;
               }
            }

            int var16 = var0.guiWidth() / 2;
            int var7 = var1.font.width(var3);
            int var8 = var1.font.width(var4);
            int var9 = var7 + var8;
            int var10 = var16 - var9 / 2;
            int var11 = var0.guiHeight() - 70;
            var0.fill(var10 - 6, var11 - 3, var10 + var9 + 6, var11 + 10, -1879048192);
            var0.drawString(var1.font, var3, var10, var11, -6645094, false);
            var0.drawString(var1.font, var4, var10 + var7, var11, var5, false);
            if (System.currentTimeMillis() < laneFailUntil) {
               String var12 = Texts.tr("tool.no_path");
               int var13 = var1.font.width(var12);
               int var14 = var11 - 13;
               var0.fill(var16 - var13 / 2 - 5, var14 - 3, var16 + var13 / 2 + 5, var14 + 10, -1879048192);
               var0.drawString(var1.font, var12, var16 - var13 / 2, var14, -43691, false);
            }

            String var17 = CrowdRenderer.noRouteName();
            if (var17 != null) {
               String var18 = Texts.tr("tool.warn_path", var17);
               int var19 = var1.font.width(var18);
               int var15 = var11 - 13;
               var0.fill(var16 - var19 / 2 - 5, var15 - 3, var16 + var19 / 2 + 5, var15 + 10, -1879048192);
               var0.drawString(var1.font, var18, var16 - var19 / 2, var15, -43691, false);
            }
         }
      }
   }

   private static void renderSelectHud(GuiGraphics var0, Minecraft var1) {
      if (EditTool.selectMode || EditTool.groundMode) {
         CrowdData.Emitter var2 = EditTool.selected();
         String var3;
         int var4;
         String var5;
         if (EditTool.groundMode) {
            int var6 = var2 != null && var2.groundBlocks != null ? var2.groundBlocks.size() : 0;
            String var7 = var2 != null && var2.groundMode == 1 ? Texts.tr("edit.exclude") : Texts.tr("edit.include");
            var3 = Texts.tr("tool.pick_ground", var7, var6);
            var4 = -8398593;
            var5 = Texts.tr("tool.pick_ground_help");
         } else {
            StringBuilder var10 = new StringBuilder();
            if (var2 != null && var2.mobs != null) {
               for (CrowdData.Emitter.MobWeight var8 : var2.mobs) {
                  if (var10.length() > 0) {
                     var10.append("   ");
                  }

                  var10.append(MobLibrary.nameOf(var8.id));
                  var10.append(' ').append(Math.round(EditTool.mobShareOf(var2, var8.id) * 100.0)).append('%');
               }
            }

            var3 = Texts.tr("tool.pick_object", var10.length() == 0 ? Texts.tr("tool.pick_object_empty") : var10.toString());
            var4 = -11172;
            var5 = Texts.tr("tool.pick_object_help");
         }

         int var11 = var0.guiHeight() - 66;
         int var13 = var1.font.width(var3);
         int var14 = var1.font.width(var5);
         int var9 = Math.max(var13, var14);
         var0.fill(var0.guiWidth() / 2 - var9 / 2 - 5, var11 - 3, var0.guiWidth() / 2 + var9 / 2 + 5, var11 + 20, -1879048192);
         var0.drawCenteredString(var1.font, var3, var0.guiWidth() / 2, var11, var4);
         var0.drawCenteredString(var1.font, var5, var0.guiWidth() / 2, var11 + 10, -2236963);
      }
   }

   public static void onRegisterCommands(com.mojang.brigadier.CommandDispatcher<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> var0) {
      var0
         .register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal(
                                    "bustling"
                                 )
                                 .then(
                                    net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal("reload")
                                       .executes(
                                          var0x -> {
                                             CrowdData.load();
                                             ToolConfig.load();
                                             endPath();
                                             quiet(
                                                () -> Component.literal(
                                                   Texts.tr("debug.reloaded", 
                                                      CrowdData.EMITTERS.size(), CrowdData.totalCount()
                                                   )
                                                ),
                                                false
                                             );
                                             return 1;
                                          }
                                       )
                                 ))
                              .then(net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal("clear").executes(var0x -> {
                                 CrowdData.clear();
                                 AREA_POINTS.clear();
                                 endPath();
                                 quiet(() -> Component.literal(Texts.tr("debug.cleared")), false);
                                 return 1;
                              })))
                           .then(
                              net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal("list")
                                 .executes(
                                    var0x -> {
                                       quiet(
                                          () -> Component.literal(
                                             Texts.tr("debug.groups", CrowdData.EMITTERS.size(), CrowdData.totalCount())
                                          ),
                                          false
                                       );
                                       return 1;
                                    }
                                 )
                           ))
                        .then(net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal("endpath").executes(var0x -> {
                           endPath();
                           quiet(() -> Component.literal(Texts.tr("debug.path_ended")), false);
                           return 1;
                        })))
                     .then(net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal("count").then(net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument("n", IntegerArgumentType.integer(0, 5000)).executes(var0x -> {
                        ToolConfig.density = Math.max(1, Math.min(200, IntegerArgumentType.getInteger(var0x, "n")));
                        ToolConfig.save();
                        quiet(() -> Component.literal(Texts.tr("debug.density", ToolConfig.density)), false);
                        return 1;
                     }))))
                  .then(net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal("demo").executes(var0x -> {
                     int var1 = CrowdDemo.spawn();
                     if (var1 <= 0) {
                        return 0;
                     } else {
                        quiet(() -> Component.literal(Texts.tr("debug.examples", var1)), false);
                        return 1;
                     }
                  })))
               .then(net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal("test").executes(var0x -> {
                  Minecraft var1 = Minecraft.getInstance();
                  if (var1.player != null) {
                     double var2 = var1.player.getX();
                     double var4 = var1.player.getY();
                     double var6 = var1.player.getZ();
                     CrowdData.Emitter var8 = new CrowdData.Emitter("test" + (CrowdData.EMITTERS.size() + 1), "region");
                     var8.a = new double[]{var2 - 8.0, var4, var6 - 8.0};
                     var8.b = new double[]{var2 + 8.0, var4, var6 + 8.0};
                     var8.count = Math.max(10, Math.min(ToolConfig.density * 4, 60));
                     CrowdData.EMITTERS.add(var8);
                     CrowdData.save();
                     quiet(() -> Component.literal(Texts.tr("debug.sample")), false);
                  }

                  return 1;
               }))
         );
   }
}
