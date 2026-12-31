package dev.bustling;

import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult.Type;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent.Pre;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage;

public final class ToolAim {
   static final double REACH = 70.0;
   private static ToolAim.Preview preview;

   private ToolAim() {
   }

   static void beginFrame(Pre var0) {
      preview = null;
      NodeTool.resetAim();
      RenderPolicy.beginFrame();
   }

   static ToolAim.Preview current(Minecraft var0) {
      if (preview == null) {
         LocalPlayer var1 = var0.player;
         String var2 = var0.level.dimension().location().toString();
         Vec3 var3 = ClientOnly.raycast(var1, 70.0);
         boolean var4 = selectionMode() == ToolConfig.Mode.DELETE;
         boolean var5 = var4 || ToolItems.isObject(var1.getMainHandItem()) || ToolItems.isCopy(var1.getMainHandItem());
         CrowdData.Emitter var6 = var5 ? DiffuserClient.target(var2, var1.getEyePosition(), var1.getViewVector(1.0F), var3) : null;
         if (var6 == null && var4) {
            var6 = SoundDeviceClient.target(var2, var1.getEyePosition(), var1.getViewVector(1.0F), var3);
         }

         Vec3 var7 = var4 && var6 != null ? var3 : layoutRay(var1, 70.0);
         CrowdData.Emitter var8 = var6 == null ? shapeAt(var2, var7, var4) : null;
         preview = new ToolAim.Preview(var7, var6, var8);
      }

      return preview;
   }

   public static boolean previewEnabled(RenderLevelStageEvent var0) {
      return var0.getStage() != Stage.AFTER_TRANSLUCENT_BLOCKS ? false : (WorldSystem.enabled || holdingTool()) && RenderPolicy.allowToolRender();
   }

   public static boolean holdingTool() {
      LocalPlayer var0 = Minecraft.getInstance().player;
      return var0 != null && (ToolItems.kind(var0.getMainHandItem()) != null || ToolItems.kind(var0.getOffhandItem()) != null);
   }

   static ToolItems.Kind activeTool(Minecraft var0) {
      if (var0.player == null) {
         return null;
      } else {
         ToolItems.Kind var1 = ToolItems.kind(var0.player.getMainHandItem());
         return var1 == null ? ToolItems.kind(var0.player.getOffhandItem()) : var1;
      }
   }

   public static ToolConfig.Mode selectionMode() {
      Minecraft var0 = Minecraft.getInstance();
      return isDrawing(var0) && ToolItems.isRegion(var0.player.getMainHandItem()) ? ToolConfig.mode : ToolConfig.Mode.AREA;
   }

   public static Vec3 previewRay(Player var0, double var1) {
      Minecraft var3 = Minecraft.getInstance();
      if (var0 == var3.player && var1 == 70.0 && isDrawing(var3)) {
         Vec3 var4 = current(var3).hit();
         return var4 != null && selectionMode() != ToolConfig.Mode.DELETE && SablePlots.reserved(var3.level, var4.x, var4.z) ? null : var4;
      } else {
         return layoutRay(var0, var1);
      }
   }

   public static Vec3 placementRay(Player var0, double var1) {
      Minecraft var3 = Minecraft.getInstance();
      if (var0 != null && var3.level != null && ToolConfig.mode != ToolConfig.Mode.NODES) {
         if (ToolConfig.mode == ToolConfig.Mode.DELETE) {
            Vec3 var4 = ClientOnly.raycast(var0, var1);
            if (var4 != null) {
               String var5 = var3.level.dimension().location().toString();
               if (DiffuserClient.target(var5, var0.getEyePosition(), var0.getViewVector(1.0F), var4) != null
                  || SoundDeviceClient.target(var5, var0.getEyePosition(), var0.getViewVector(1.0F), var4) != null) {
                  return var4;
               }
            }
         }

         Vec3 var6 = layoutRay(var0, var1);
         if (var6 != null && ToolConfig.mode == ToolConfig.Mode.AREA && SablePlots.reserved(var3.level, var6.x, var6.z)) {
            ToolHud.notify(Texts.tr("notice.sable_devices_only"));
            return null;
         } else {
            return var6;
         }
      } else {
         return null;
      }
   }

   public static Vec3 layoutRay(Player var0, double var1) {
      ClientLevel var3 = Minecraft.getInstance().level;
      if (var0 != null && var3 != null) {
         Vec3 var4 = var0.getEyePosition();
         Vec3 var5 = var4.add(var0.getViewVector(1.0F).scale(var1));
         BlockHitResult var6 = var3.clip(new ClipContext(var4, var5, Block.OUTLINE, Fluid.WATER, var0));
         if (var6.getType() != Type.BLOCK) {
            return null;
         } else {
            BlockPos var7 = var6.getBlockPos();
            double var8 = var7.getX() + 0.5;
            double var10 = var7.getZ() + 0.5;
            double var12 = var6.getLocation().y;
            if (var3.getFluidState(var7).is(FluidTags.WATER)) {
               double var14 = CrowdWater.surface(var3, var8, var7.getY(), var10);
               if (Double.isFinite(var14)) {
                  var12 = Math.max(var12, var14);
               }
            }

            return new Vec3(var8, var12, var10);
         }
      } else {
         return null;
      }
   }

   public static CrowdData.Emitter highlightShape(double[] var0) {
      Minecraft var1 = Minecraft.getInstance();
      if (isDrawing(var1)) {
         if (selectionMode() == ToolConfig.Mode.NODES) {
            return NodeTool.highlight(var1);
         } else {
            return fixedSelectionMode() ? null : current(var1).shape();
         }
      } else {
         return var1.level != null && var0 != null && activeTool(var1) == ToolItems.Kind.COPY
            ? shapeAt(var1.level.dimension().location().toString(), new Vec3(var0[0], var0[1], var0[2]), false)
            : null;
      }
   }

   public static CrowdData.Emitter deletionHighlight() {
      Minecraft var0 = Minecraft.getInstance();
      return isDrawing(var0) && selectionMode() == ToolConfig.Mode.DELETE ? current(var0).shape() : null;
   }

   public static CrowdData.Emitter editingSelection() {
      CrowdData.Emitter var0 = fixedSelectionMode() ? EditTool.selected() : null;
      return LayoutFilter.shows(var0) ? var0 : null;
   }

   public static CrowdData.Emitter editShapeAt(Vec3 var0) {
      Minecraft var1 = Minecraft.getInstance();
      if (var1.level == null) {
         return null;
      } else {
         String var2 = var1.level.dimension().location().toString();
         CrowdData.Emitter var3 = shapeAt(var2, var0, false);
         return var3 == null ? shapeAt(var2, var0, true) : var3;
      }
   }

   public static CrowdData.Emitter nearbyShapeAt(Vec3 var0) {
      Minecraft var1 = Minecraft.getInstance();
      return var1.level != null && activeTool(var1) != ToolItems.Kind.POINT ? shapeAt(var1.level.dimension().location().toString(), var0, true) : null;
   }

   static boolean fixedSelectionMode() {
      Minecraft var0 = Minecraft.getInstance();
      return var0.player != null && ToolItems.isObject(var0.player.getMainHandItem()) && (EditTool.groundMode || EditTool.selectMode);
   }

   private static boolean isDrawing(Minecraft var0) {
      return var0.level != null && var0.player != null && ToolItems.isDrawingTool(var0.player.getMainHandItem());
   }

   private static CrowdData.Emitter shapeAt(String var0, Vec3 var1, boolean var2) {
      if (var1 == null) {
         return null;
      } else {
         ClientLevel var3 = Minecraft.getInstance().level;
         UUID var4 = SablePlots.plotAt(var3, var1.x, var1.z);
         if (var4 == null || var2 && selectionMode() == ToolConfig.Mode.DELETE) {
            CrowdData.Emitter var5 = null;
            double var6 = Double.POSITIVE_INFINITY;

            for (CrowdData.Emitter var9 : CrowdData.EMITTERS) {
               if (var0.equals(var9.dim)
                  && !SoundDeviceData.isAnyDevice(var9)
                  && LayoutFilter.shows(var9)
                  && !InfoPoints.isPoint(var9)
                  && !JurisdictionZones.isJurisdiction(var9)
                  && (var9.subLevel != null ? var9.subLevel.equals(var4) : var4 == null || SablePlots.validSpace(var3, var9, var4))
                  && (var2 || var9.enabled && CrowdBounds.inside(var9, var1.x, var1.z, 0.0))) {
                  double var10 = LayoutSurface.hitDistance(var9, var1, var2);
                  if (Double.isFinite(var10) && betterCandidate(var9, var10, var5, var6, var1)) {
                     var6 = var10;
                     var5 = var9;
                  }
               }
            }

            return var5;
         } else {
            return null;
         }
      }
   }

   private static boolean betterCandidate(CrowdData.Emitter var0, double var1, CrowdData.Emitter var3, double var4, Vec3 var6) {
      if (var3 == null) {
         return true;
      } else if (Math.abs(var1 - var4) > 0.35) {
         return var1 < var4;
      } else {
         boolean var7 = horizontalContained(var0, var6);
         boolean var8 = horizontalContained(var3, var6);
         if (var7 != var8) {
            return var7;
         } else {
            double var9 = footprintArea(var0);
            double var11 = footprintArea(var3);
            if (Math.abs(var9 - var11) > 0.25) {
               return var9 < var11;
            } else {
               if (var0.isLine() && var3.isLine()) {
                  double var13 = centerlineDistance(var0, var6);
                  double var15 = centerlineDistance(var3, var6);
                  if (Math.abs(var13 - var15) > 0.05) {
                     return var13 < var15;
                  }
               }

               return var1 <= var4 + 0.02;
            }
         }
      }
   }

   private static boolean horizontalContained(CrowdData.Emitter var0, Vec3 var1) {
      if (var0.isLine()) {
         LayoutSegments.Hit var2 = LayoutSegments.nearest(var0, var1.x, var1.z);
         return var2 != null && Math.sqrt(var2.distanceSquared()) <= Math.max(0.5, var0.width) * 0.5 + 1.0E-6;
      } else {
         return !NodeGeometry.openBoundary(var0) && CrowdBounds.inside(var0, var1.x, var1.z, 0.0);
      }
   }

   static double footprintArea(CrowdData.Emitter var0) {
      if (var0 == null) {
         return Double.POSITIVE_INFINITY;
      } else if (var0.isLine()) {
         return Math.max(0.25, var0.pathLength()) * Math.max(0.5, var0.width);
      } else {
         List var1 = NodeGeometry.polygon(var0);
         if (var1 != null && var1.size() >= 3) {
            double var2 = CrowdBounds.area(var1);
            if (var2 > 0.0) {
               return var2;
            }
         }

         return var0.a != null && var0.b != null ? Math.max(0.01, Math.abs(var0.b[0] - var0.a[0]) * Math.abs(var0.b[2] - var0.a[2])) : Double.POSITIVE_INFINITY;
      }
   }

   private static double centerlineDistance(CrowdData.Emitter var0, Vec3 var1) {
      LayoutSegments.Hit var2 = LayoutSegments.nearest(var0, var1.x, var1.z);
      return var2 == null ? Double.POSITIVE_INFINITY : Math.sqrt(var2.distanceSquared());
   }

   record Preview(Vec3 hit, CrowdData.Emitter diffuser, CrowdData.Emitter shape) {
      CrowdData.Emitter target() {
         return this.diffuser == null ? this.shape : this.diffuser;
      }
   }
}
