package dev.bustling;
import net.minecraftforge.event.TickEvent;

import com.google.gson.Gson;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.InputEvent.Key;
import org.joml.Matrix4f;

public final class NodeTool {
   static final int COLOR = 12429805;
   private static final Gson GSON = new Gson();
   private static final double REACH = 70.0;
   private static final double RADIUS_PER_PIXEL = 0.05555555555555555;
   private static final Map<CrowdData.Emitter, List<double[]>> FILLED_CONTOURS = new WeakHashMap<>();
   private static NodeTool.Pick hover;
   private static NodeTool.LinePick lineHover;
   private static boolean scanned;
   private static NodeTool.Edit edit;
   private static boolean resetHeld;

   private NodeTool() {
   }

   static boolean active(Minecraft var0) {
      return var0.level != null
         && var0.player != null
         && var0.screen == null
         && ToolConfig.mode == ToolConfig.Mode.NODES
         && ToolItems.isRegion(var0.player.getMainHandItem());
   }

   public static boolean attack(Minecraft var0) {
      if (!active(var0)) {
         return false;
      } else if (edit != null && edit.movement != null) {
         finishMove(var0);
         clear();
         return true;
      } else if (edit != null && edit.roundedChanged()) {
         finish(var0, true);
         return true;
      } else {
         resetAim();
         scanAim(var0);
         if (hover != null) {
            if (edit != null && ClientCrowdStore.planningReady()) {
               PlannerLayout var1 = new PlannerLayout(edit.target.layout);
               PlannerLayout var2 = new PlannerLayout(hover.layout);
               if (PathBranches.pair(var1, edit.target.index, var2, hover.index)) {
                  PathBranches.Join var3 = PathBranches.join(var1, edit.target.index, var2, hover.index);
                  if (var3 != null && !commitLayouts(List.of(var3.parent(), var3.child())).isEmpty()) {
                     clear();
                     ToolSounds.commit();
                     ToolHud.notify(Texts.tr("planner.branch_joined"));
                  } else {
                     ToolHud.notify(Texts.tr("planner.branch_invalid"));
                  }

                  return true;
               }
            }

            if (edit != null && edit.target.layout == hover.layout && edit.target.index == hover.index) {
               clear();
            } else {
               edit = new NodeTool.Edit(var0.level, hover);
            }
         } else if (lineHover != null) {
            insertOnLine(var0, lineHover);
         } else {
            clear();
         }

         return true;
      }
   }

   static void resetCorner(Minecraft var0) {
      if (!resetHeld) {
         resetHeld = var0.options.keyUse.isDown();
         if (edit != null) {
            finish(var0, false);
         } else {
            resetAim();
            scanAim(var0);
            if (hover != null) {
               save(hover, 0.0);
            }
         }
      }
   }

   private static void finish(Minecraft var0, boolean var1) {
      NodeTool.Edit var2 = edit;
      edit = null;
      resetAim();
      if (var0.level == var2.level && CrowdData.EMITTERS.contains(var2.target.layout)) {
         save(var2.target, var1 ? var2.radius() : 0.0);
      }
   }

   private static void save(NodeTool.Pick var0, double var1) {
      if (ClientCrowdStore.planningReady() && NodeGeometry.set(var0.layout, var0.index, var1)) {
         CrowdData.save();
      }
   }

   public static boolean drag(Minecraft var0, double var1) {
      if (edit == null) {
         return false;
      } else if (var0.level != edit.level || !CrowdData.EMITTERS.contains(edit.target.layout)) {
         clear();
         return false;
      } else if (!active(var0) || !var0.isWindowActive()) {
         clear();
         return false;
      } else if (Screen.hasControlDown()) {
         if (edit.movement == null) {
            edit.movement = new PlannerLayout(edit.target.layout);
         }

         return false;
      } else {
         if (edit.movement != null) {
            finishMove(var0);
         }

         if (Screen.hasAltDown() && !(edit.target.limit <= 0.0)) {
            if (Double.isFinite(var1) && var1 != 0.0) {
               double var3 = edit.radius();
               edit.drag = Compat1201.clamp(edit.drag + var1 * 0.05555555555555555, 0.0, edit.ceiling());
               if (var3 != edit.radius()) {
                  edit.preview = null;
               }
            }

            return true;
         } else {
            return false;
         }
      }
   }

   public static void afterTurn(Minecraft var0) {
      if (edit != null && edit.movement != null && active(var0) && ClientCrowdStore.planningReady()) {
         Vec3 var1 = ToolAim.layoutRay(var0.player, 70.0);
         if (var1 != null && var0.level.getWorldBorder().isWithinBounds(var1.x, var1.z)) {
            if (!SablePlots.reserved(var0.level, var1.x, var1.z)) {
               if (edit.movement.move(edit.target.index, new double[]{var1.x, var1.y, var1.z})) {
                  edit.movingPreview = edit.movement.preview();
               }
            }
         }
      }
   }

   private static void finishMove(Minecraft var0) {
      PlannerLayout var1 = edit.movement;
      edit.movement = null;
      edit.movingPreview = null;
      if (var1.dirty()) {
         if (edit.roundedChanged()) {
            if (edit.radius() > 0.0) {
               var1.radii.put(edit.target.index, edit.radius());
            } else {
               var1.radii.remove(edit.target.index);
            }
         }

         CrowdData.Emitter var2 = commitLayout(var1);
         if (var2 != null) {
            List var3 = NodeGeometry.controls(var2);
            int var4 = edit.target.index;
            edit = new NodeTool.Edit(var0.level, new NodeTool.Pick(var2, var4, (double[])var3.get(var4), NodeGeometry.maxRadius(var2, var3, var4)));
            ToolSounds.commit();
         }
      }
   }

   private static void insertOnLine(Minecraft var0, NodeTool.LinePick var1) {
      if (ClientCrowdStore.planningReady()) {
         PlannerLayout var2 = new PlannerLayout(var1.layout);
         double[] var3 = var1.hit.point();
         if (var2.nearNode(var3, 1.0)) {
            ToolHud.notify(Texts.tr("planner.node_spacing"));
         } else {
            int var4 = var1.hit.edge() + 1;
            if (!var2.add(var4, var3)) {
               ToolHud.notify(Texts.tr("planner.invalid_node"));
            } else {
               CrowdData.Emitter var5 = commitLayout(var2);
               if (var5 != null) {
                  List var6 = NodeGeometry.controls(var5);
                  edit = new NodeTool.Edit(var0.level, new NodeTool.Pick(var5, var4, (double[])var6.get(var4), NodeGeometry.maxRadius(var5, var6, var4)));
                  resetAim();
                  ToolSounds.commit();
               }
            }
         }
      }
   }

   private static CrowdData.Emitter commitLayout(PlannerLayout var0) {
      List var1 = commitLayouts(List.of(var0));
      return var1.isEmpty() ? null : (CrowdData.Emitter)Compat1201.first(var1);
   }

   private static List<CrowdData.Emitter> commitLayouts(List<PlannerLayout> var0) {
      LinkedHashMap var1 = new LinkedHashMap();

      for (PlannerLayout var2 : var0) {
         int var4 = CrowdData.EMITTERS.indexOf(var2.original);
         if (var4 >= 0 && var2.canApplyTo(var2.original) && ClientCrowdStore.planningReady()) {
            CrowdData.Emitter var5 = (CrowdData.Emitter)GSON.fromJson(GSON.toJsonTree(var2.original), CrowdData.Emitter.class);
            var2.assign(var5);
            if (var2.ready() && PlannerLayout.validGeometry(var5)) {
               var5.applyDensity();
               var1.put(var4, var5);
               continue;
            }

            ToolHud.notify(Texts.tr("planner.invalid"));
            return List.of();
         }

         ToolHud.notify(Texts.tr("planner.conflict"));
         return List.of();
      }

      ((Map<Integer, CrowdData.Emitter>)var1).forEach(CrowdData.EMITTERS::set);
      EditTool.rebindAfterSync();
      CrowdData.save();
      return List.copyOf(var1.values());
   }

   static void key(Key var0) {
      if (var0.getKey() == 261 && var0.getAction() == 1) {
         Minecraft var1 = Minecraft.getInstance();
         if (edit != null && active(var1) && edit.level == var1.level && ClientCrowdStore.planningReady()) {
            PlannerLayout var2 = new PlannerLayout(edit.target.layout);
            int var3 = PathBranches.detach(var2, edit.target.index, CrowdData.EMITTERS);
            if (var3 >= 0) {
               CrowdData.Emitter var6 = commitLayout(var2);
               if (var6 != null) {
                  List var5 = NodeGeometry.controls(var6);
                  edit = new NodeTool.Edit(var1.level, new NodeTool.Pick(var6, var3, (double[])var5.get(var3), NodeGeometry.maxRadius(var6, var5, var3)));
                  resetAim();
                  ToolSounds.commit();
                  ToolHud.notify(Texts.tr("planner.branch_cut"));
               }
            } else {
               PlannerLayout.Removal var4 = var2.removeNode(edit.target.index);
               if (var4 != PlannerLayout.Removal.REMOVED) {
                  ToolHud.notify(var2.removalMessage(var4));
               } else if (commitLayout(var2) != null) {
                  clear();
                  ToolSounds.deleted();
                  ToolHud.notify(Texts.tr("planner.node_deleted"));
               }
            }
         }
      }
   }

   static void tick(TickEvent.ClientTickEvent var0) {
        if (var0.phase != TickEvent.Phase.START) return;
      Minecraft var1 = Minecraft.getInstance();
      if (resetHeld && !var1.options.keyUse.isDown()) {
         resetHeld = false;
      }

      if (edit != null) {
         drag(var1, 0.0);
      }
   }

   static void clear() {
      edit = null;
      resetHeld = false;
      resetAim();
   }

   static void resetAim() {
      hover = null;
      lineHover = null;
      scanned = false;
   }

   private static NodeTool.Pick current(Minecraft var0) {
      if (edit != null) {
         return edit.target;
      } else {
         scanAim(var0);
         return hover;
      }
   }

   private static void scanAim(Minecraft var0) {
      if (!scanned) {
         scanned = true;
         LocalPlayer var1 = var0.player;
         Vec3 var2 = var1.getEyePosition();
         Vec3 var3 = var1.getViewVector(1.0F);
         Vec3 var4 = var2.add(var3.scale(70.0));
         BlockHitResult var5 = var0.level.clip(new ClipContext(var2, var4, Block.OUTLINE, Fluid.NONE, var1));
         double var6 = var5.getType() == Type.BLOCK ? Math.min(70.0, SablePlots.project(var0.level, var5.getLocation()).distanceTo(var2) + 0.75) : 70.0;
         String var8 = var0.level.dimension().location().toString();
         double var9 = Double.POSITIVE_INFINITY;

         for (CrowdData.Emitter var11 : CrowdData.EMITTERS) {
            if (var11.subLevel == null
               && var8.equals(var11.dim)
               && var11 != SelectionTool.activePath
               && LayoutFilter.shows(var11)
               && !InfoPoints.isPoint(var11)) {
               List var13 = NodeGeometry.controls(var11);

               for (int var14 = 0; var14 < var13.size(); var14++) {
                  if ((var14 != 0 || var11.branchAt == null || PathBranches.owner(var11) == var11) && (var14 != var13.size() - 1 || var11.branchEndAt == null)) {
                     double[] var15 = (double[])var13.get(var14);
                     double var16 = var15[0] - var2.x;
                     double var18 = var15[1] + 0.1 - var2.y;
                     double var20 = var15[2] - var2.z;
                     double var22 = var16 * var3.x + var18 * var3.y + var20 * var3.z;
                     if (!(var22 <= 0.0) && !(var22 > var6)) {
                        double var24 = var16 * var16 + var18 * var18 + var20 * var20;
                        if (!(var24 > 4900.0)) {
                           double var26 = Math.max(0.0, var24 - var22 * var22);
                           if (!(var26 > 0.64)) {
                              double var28 = var26 + var22 * 1.0E-5;
                              if (!(var28 >= var9)) {
                                 double var30 = NodeGeometry.maxRadius(var11, var13, var14);
                                 var9 = var28;
                                 hover = new NodeTool.Pick(var11, var14, var15, var30);
                              }
                           }
                        }
                     }
                  }
               }
            }
         }

         if (hover == null) {
            for (CrowdData.Emitter var32 : CrowdData.EMITTERS) {
               if (var32.subLevel == null
                  && var8.equals(var32.dim)
                  && var32 != SelectionTool.activePath
                  && !DiffuserData.isDiffuser(var32)
                  && !InfoPoints.isPoint(var32)
                  && LayoutFilter.shows(var32)) {
                  LayoutSegments.Hit var34 = LayoutSegments.aim(var32, var2, var3, var6, 0.65);
                  if (var34 != null) {
                     double var35 = var34.distanceSquared() + var34.depth() * 1.0E-5;
                     if (var35 < var9) {
                        var9 = var35;
                        lineHover = new NodeTool.LinePick(var32, var34);
                     }
                  }
               }
            }
         }
      }
   }

   static CrowdData.Emitter highlight(Minecraft var0) {
      NodeTool.Pick var1 = current(var0);
      return var1 != null ? var1.layout : (lineHover == null ? null : lineHover.layout);
   }

   static String status(Minecraft var0) {
      NodeTool.Pick var1 = current(var0);
      if (var1 == null) {
         return Texts.tr(lineHover == null ? "node.aim" : "node.insert_line");
      } else if (edit != null && edit.movement != null) {
         return Texts.tr("node.moving", var1.index + 1);
      } else if (var1.limit <= 0.0) {
         return Texts.tr("planner.node", var1.index + 1, NodeGeometry.controls(var1.layout).size());
      } else {
         double var2 = edit == null ? NodeGeometry.requested(var1.layout, var1.index) : edit.radius();
         return var2 == 0.0
            ? Texts.tr("node.sharp", var1.index + 1)
            : Texts.tr("node.round", var1.index + 1, String.format(Locale.ROOT, "%.2f", Math.min(var2, var1.limit)));
      }
   }

   static String hint() {
      if (edit == null) {
         return "";
      } else {
         return edit.movement != null
               || !edit.target.layout.isLine()
               || !NodeGeometry.closed(edit.target.layout)
                  && (edit.target.index <= 0 || edit.target.index + 1 >= NodeGeometry.controls(edit.target.layout).size())
            ? Texts.tr(edit.movement != null ? "node.move_hint" : (edit.target.limit > 0.0 ? "node.drag_hint" : "node.point_hint"))
            : Texts.tr("planner.branch_pick_end") + " · " + Texts.tr("node.drag_hint");
      }
   }

   static void draw(RenderLevelStageEvent var0) {
      Minecraft var1 = Minecraft.getInstance();
      if (active(var1) && ToolAim.previewEnabled(var0)) {
         NodeTool.Pick var2 = current(var1);
         Vec3 var3 = var0.getCamera().getPosition();
         PoseStack var4 = var0.getPoseStack();
         BufferSource var5 = var1.renderBuffers().bufferSource();
         RenderType var6 = OverlayQuads.layer();
         VertexConsumer var7 = var5.getBuffer(var6);
         var4.pushPose();
         var4.translate(-var3.x, -var3.y, -var3.z);
         Matrix4f var8 = var4.last().pose();
         String var9 = var1.level.dimension().location().toString();

         for (CrowdData.Emitter var10 : CrowdData.EMITTERS) {
            if (var10.subLevel == null
               && var9.equals(var10.dim)
               && var10 != SelectionTool.activePath
               && LayoutFilter.shows(var10)
               && !InfoPoints.isPoint(var10)) {
               List var12 = NodeGeometry.controls(var10);
               boolean var13 = edit != null && edit.target.layout == var10;
               if (var13 && edit.movement != null) {
                  var12 = edit.movement.nodes;
               }

               for (int var14 = 0; var14 < var12.size(); var14++) {
                  double[] var15 = (double[])var12.get(var14);
                  if (!(var3.distanceToSqr(var15[0], var15[1], var15[2]) > 4900.0)) {
                     boolean var16 = var2 != null && var2.layout == var10 && var2.index == var14;
                     if (var16) {
                        SelectionRenderer.marker(var7, var8, var15, 0.98F, 0.92F, 1.0F, 1.0F);
                        if (var13) {
                           drawRing(var7, var8, var3, var15);
                        }
                     } else if (var10.pathJunctions != null && var10.pathJunctions.containsKey(var14)) {
                        SelectionRenderer.marker(var7, var8, var15, 0.43F, 0.89F, 0.75F, 0.95F);
                     } else {
                        SelectionRenderer.marker(var7, var8, var15, 0.74F, 0.66F, 0.93F, 0.72F);
                     }
                  }
               }
            }
         }

         if (var2 == null && lineHover != null) {
            SelectionRenderer.marker(var7, var8, lineHover.hit.point(), 0.98F, 0.92F, 1.0F, 0.9F);
         }

         var4.popPose();
         var5.endBatch(var6);
      }
   }

   private static void drawRing(VertexConsumer var0, Matrix4f var1, Vec3 var2, double[] var3) {
      double var4 = 0.54 + 0.08 * Math.sin(PlannerDashes.phase(Math.PI * 2, 5.0));
      double var6 = var3[1] + 0.14;
      double[] var8 = new double[]{var3[0] + var4, var6, var3[2]};

      for (int var9 = 1; var9 <= 32; var9++) {
         double var10 = (Math.PI * 2) * var9 / 32.0;
         double[] var12 = new double[]{var3[0] + Math.cos(var10) * var4, var6, var3[2] + Math.sin(var10) * var4};
         SelectionRenderer.thickSeg(var0, var1, var2, var8, var12, 1.0F, 1.0F, 1.0F, 0.96F, 0.032);
         var8 = var12;
      }
   }

   static boolean visibleEmitter(CrowdData.Emitter var0) {
      return var0.subLevel == null
         && !InfoPoints.isPoint(var0)
         && LayoutFilter.shows(var0)
         && !NodeGeometry.openBoundary(var0)
         && SelectionVisuals.visibleEmitter(var0);
   }

   static List<double[]> previewPath(CrowdData.Emitter var0) {
      return edit != null && edit.target.layout == var0 ? edit.contour() : NodeGeometry.path(var0);
   }

   static List<double[]> previewPolygon(CrowdData.Emitter var0) {
      return edit != null && edit.target.layout == var0 ? edit.contour() : NodeGeometry.polygon(var0);
   }

   static boolean hasPolygon(CrowdData.Emitter var0) {
      List var1 = previewPolygon(var0);
      return var1 != null && var1.size() >= 3;
   }

   static List<int[]> triangles(Map<CrowdData.Emitter, List<int[]>> var0, CrowdData.Emitter var1, Function<CrowdData.Emitter, List<int[]>> var2) {
      List var3 = previewPolygon(var1);
      if (FILLED_CONTOURS.put(var1, var3) != var3) {
         var0.remove(var1);
      }

      return (List<int[]>)var0.computeIfAbsent(var1, var2);
   }

   static void markControl(VertexConsumer var0, Matrix4f var1, double[] var2, float var3, float var4, float var5, float var6, List<double[]> var7) {
      if (!NodeGeometry.sample(var7, var2)) {
         SelectionRenderer.marker(var0, var1, var2, var3, var4, var5, var6);
      }
   }

   private static final class Edit {
      final Object level;
      final NodeTool.Pick target;
      double drag;
      final double initialRadius;
      List<double[]> preview;
      PlannerLayout movement;
      CrowdData.Emitter movingPreview;

      Edit(Object var1, NodeTool.Pick var2) {
         this.level = var1;
         this.target = var2;
         double var3 = NodeGeometry.requested(var2.layout, var2.index);
         this.drag = Math.min(var3, this.ceiling());
         this.initialRadius = this.radius();
      }

      double ceiling() {
         return Math.max(0.25, this.target.limit);
      }

      double radius() {
         return !(this.target.limit <= 0.0) && !(this.drag <= 0.0) ? Math.min(this.ceiling(), Math.max(0.25, Math.round(this.drag * 20.0) / 20.0)) : 0.0;
      }

      boolean roundedChanged() {
         return this.radius() != this.initialRadius;
      }

      List<double[]> contour() {
         if (this.movement == null && this.roundedChanged()) {
            if (this.preview == null) {
               this.preview = NodeGeometry.preview(this.target.layout, this.target.index, this.radius());
            }

            return this.preview;
         } else {
            CrowdData.Emitter var1 = this.movingPreview == null ? this.target.layout : this.movingPreview;
            return var1.isLine() ? NodeGeometry.path(var1) : NodeGeometry.polygon(var1);
         }
      }
   }

   private record LinePick(CrowdData.Emitter layout, LayoutSegments.Hit hit) {
   }

   private record Pick(CrowdData.Emitter layout, int index, double[] point, double limit) {
   }
}
