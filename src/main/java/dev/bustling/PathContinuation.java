package dev.bustling;

import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.InputEvent.Key;

final class PathContinuation {
   private static boolean reverse;
   private static CrowdEdits.Key selected;

   private PathContinuation() {
   }

   static boolean place(Vec3 var0) {
      Minecraft var1 = Minecraft.getInstance();
      if (var1.level == null) {
         return false;
      } else if (SablePlots.reserved(var1.level, var0.x, var0.z)) {
         return invalid("notice.sable_devices_only");
      } else {
         String var2 = var1.level.dimension().location().toString();
         CrowdData.Emitter var3 = SelectionTool.activePath;
         if (var3 != null && !var2.equals(var3.dim)) {
            clear();
            var3 = null;
         }

         PathContinuation.End var4 = endpoint(var0, var2, var3);
         if (var3 == null && var4 != null) {
            select(var4.row, var4.index == 0, true);
            ToolHud.notify(Texts.tr("path.resumed"));
            ToolUi.flash();
            return true;
         } else if (var3 == null) {
            var3 = new CrowdData.Emitter("line-" + UUID.randomUUID().toString().substring(0, 8), "line");
            SelectionTool.applyToolSettings(var3);
            var3.dim = var2;
            var3.stepHeight = PathSettings.get();
            PlannerLayout var11 = new PlannerLayout(var3, false);
            var11.add(0, point(var0));
            var11.assign(var3);
            select(var3, false, false);
            LayoutHistory.record();
            feedback(var0, 1);
            return true;
         } else {
            PlannerLayout var5 = new PlannerLayout(var3, CrowdData.EMITTERS.contains(var3));
            if (flipped(var3)) {
               PlannerTopology.arc(var5, var5.nodes.size() - 1, var5.nodes.size(), true).apply(var5, false);
            }

            if (var5.branchAt == null && var5.nodes.size() >= 3 && near(var0, Compat1201.first(var5.nodes))) {
               var5.closed = true;
               if (!var5.ready()) {
                  return invalid("notice.loop_minimum");
               } else {
                  commit(var5, var3, null, true);
                  WandLaser.placed(var0, ToolConfig.Mode.PATH);
                  ToolSounds.commit();
                  ToolHud.notify(Texts.tr("notice.loop_created"));
                  return true;
               }
            } else if (var4 != null) {
               if (var3.branchAt == null && var4.row.branchAt == null) {
                  PlannerLayout var6 = new PlannerLayout(var4.row);
                  PlannerTopology.Chain var7 = PlannerTopology.join(var5, var5.nodes.size() - 1, var6, var4.index);
                  CrowdData.Emitter var8 = CrowdData.EMITTERS.contains(var3) ? var3 : var4.row;
                  CrowdData.Emitter var9 = var8 == var3 ? var4.row : null;
                  var7.apply(var5, false);
                  if (var5.ready() && var5.nodes.size() <= 1024) {
                     commit(var5, var8, var9, false);
                     feedback(var0, var5.nodes.size());
                     ToolHud.notify(Texts.tr("path.joined"));
                     return true;
                  } else {
                     return invalid("notice.max_points");
                  }
               } else {
                  return invalid("planner.branch_detach_first");
               }
            } else if (!var5.add(var5.nodes.size(), point(var0))) {
               return invalid(var5.nodes.size() >= 1024 ? "notice.max_points" : "notice.point_duplicate");
            } else {
               commit(var5, var3, null, false);
               feedback(var0, var5.nodes.size());
               return true;
            }
         }
      }
   }

   private static boolean invalid(String var0) {
      ToolHud.notify(Texts.tr(var0));
      return true;
   }

   private static void feedback(Vec3 var0, int var1) {
      WandLaser.placed(var0, ToolConfig.Mode.PATH);
      ToolSounds.place(var1);
      ToolHud.notify(Texts.tr("notice.path_count", var1));
      ToolUi.flash();
   }

   private static void commit(PlannerLayout var0, CrowdData.Emitter var1, CrowdData.Emitter var2, boolean var3) {
      var0.assign(var1);
      var1.applyDensity();
      if (var1.bornAt == 0L) {
         var1.bornAt = System.currentTimeMillis();
      }

      if (var2 != null) {
         CrowdData.EMITTERS.remove(var2);
      }

      if (!CrowdData.EMITTERS.contains(var1)) {
         CrowdData.EMITTERS.add(var1);
      }

      if (var3) {
         SelectionTool.activePath = null;
         selected = null;
         reverse = false;
         LayoutHistory.mark(null);
      } else {
         select(var1, false, false);
      }

      EditTool.rebindAfterSync();
      CrowdData.save();
   }

   static List<double[]> preview() {
      CrowdData.Emitter var0 = SelectionTool.activePath;
      if (var0 != null && var0.path != null) {
         List var1 = NodeGeometry.path(var0);
         return flipped(var0) ? Compat1201.reversed(var1) : var1;
      } else {
         return List.of();
      }
   }

   static void finish(CrowdData.Emitter var0) {
      clear();
   }

   static void clear() {
      SelectionTool.activePath = null;
      reverse = false;
      selected = null;
      LayoutHistory.anchor(null);
   }

   private static void select(CrowdData.Emitter var0, boolean var1, boolean var2) {
      SelectionTool.activePath = var0;
      selected = CrowdEdits.key(var0);
      reverse = var1;
      LayoutHistory.Cursor var3 = LayoutHistory.cursor(LayoutHistory.Editor.PATH, var0, CrowdData.EMITTERS.contains(var0), var1);
      if (var2) {
         LayoutHistory.anchor(var3);
      } else {
         LayoutHistory.mark(var3);
      }
   }

   private static boolean flipped(CrowdData.Emitter var0) {
      return reverse && CrowdEdits.key(var0).equals(selected);
   }

   private static PathContinuation.End endpoint(Vec3 var0, String var1, CrowdData.Emitter var2) {
      double var3 = 0.5625;
      PathContinuation.End var5 = null;

      for (CrowdData.Emitter var6 : CrowdData.EMITTERS) {
         if (var6 != var2
            && var6.subLevel == null
            && var1.equals(var6.dim)
            && var6.isLine()
            && LayoutFilter.shows(var6)
            && var6.path.size() >= 2
            && NodeGeometry.controls(var6).size() == var6.path.size()) {
            int[] var11;
            for (int var8 : var11 = new int[]{0, var6.path.size() - 1}) {
               if ((var8 != 0 || var6.branchAt == null) && (var8 != var6.path.size() - 1 || var6.branchEndAt == null)) {
                  double[] var12 = var6.path.get(var8);
                  double var13 = (var0.x - var12[0]) * (var0.x - var12[0]) + (var0.z - var12[2]) * (var0.z - var12[2]);
                  if (!(var13 > var3) && !(Math.abs(var0.y - var12[1]) > 1.0)) {
                     var3 = var13;
                     var5 = new PathContinuation.End(var6, var8);
                  }
               }
            }
         }
      }

      return var5;
   }

   private static boolean near(Vec3 var0, double[] var1) {
      return Math.hypot(var0.x - var1[0], var0.z - var1[2]) < 0.4 && Math.abs(var0.y - var1[1]) < 1.0;
   }

   private static double[] point(Vec3 var0) {
      return new double[]{var0.x, var0.y, var0.z};
   }

   static boolean shortcut(int var0, int var1) {
      return (var0 == 90 || var0 == 89) && ((var1 & 2) != 0 || Screen.hasControlDown());
   }

   static void key(Key var0) {
      Minecraft var1 = Minecraft.getInstance();
      if (var0.getAction() == 1
         && var1.screen == null
         && var1.player != null
         && var1.level != null
         && ToolConfig.mode == ToolConfig.Mode.PATH
         && ToolItems.isRegion(var1.player.getMainHandItem())
         && shortcut(var0.getKey(), var0.getModifiers())) {
         step(var0.getKey() == 89);
      }
   }

   static void step(boolean var0) {
      Minecraft var1 = Minecraft.getInstance();
      if (var1.level != null && ClientCrowdStore.planningReady()) {
         LayoutHistory.Result var2 = LayoutHistory.step(var1.level.dimension().location().toString(), var0);
         if (var2.status() == LayoutHistory.Status.APPLIED) {
            LayoutHistory.Cursor var3 = var2.cursor();
            CrowdData.Emitter var4 = var3 != null && var3.editor() == LayoutHistory.Editor.PATH ? var3.resolve() : null;
            if (var4 == null) {
               clear();
            } else {
               select(var4, var3.reverse(), true);
            }

            EditTool.rebindAfterSync();
         }

         ToolHud.notify(LayoutHistory.message(var2.status(), var0));
      }
   }

   private record End(CrowdData.Emitter row, int index) {
   }
}
