package dev.bustling;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

public final class DeleteTool {
   public static final double HIT_RADIUS = 6.0;

   private DeleteTool() {
   }

   public static void handleAt(Vec3 var0) {
      if (!DeviceDelete.tryDelete(var0)) {
         CrowdData.Emitter var1 = findAt(var0);
         Minecraft var2 = Minecraft.getInstance();
         if (var1 != null) {
            CrowdData.EMITTERS.remove(var1);
            if (EditTool.selected() == var1) {
               EditTool.clear();
            }

            ToolSounds.deleted();
            CrowdData.save();
            Bustling.LOGGER.info("[Bustling] deleted emitter {} ({}), {} left", new Object[]{var1.id, var1.type, CrowdData.EMITTERS.size()});
         }
      }
   }

   public static CrowdData.Emitter findAt(Vec3 var0) {
      return ToolAim.nearbyShapeAt(var0);
   }

   public static double distance(CrowdData.Emitter var0, Vec3 var1) {
      if (DiffuserData.isDiffuser(var0)) {
         return Double.POSITIVE_INFINITY;
      } else if (CrowdBounds.polygon(var0)) {
         return PolygonTool.distance(var0, var1);
      } else if (var0.isLine()) {
         return distanceToPath(NodeGeometry.path(var0), var1);
      } else {
         double var2 = Math.min(var0.a[0], var0.b[0]);
         double var4 = Math.max(var0.a[0], var0.b[0]);
         double var6 = Math.min(var0.a[2], var0.b[2]);
         double var8 = Math.max(var0.a[2], var0.b[2]);
         double var10 = Math.min(var0.a[1], var0.b[1]);
         double var12 = var10 + Math.max(0.5, var0.size);
         double var14 = clamp(var1.x, var2, var4);
         double var16 = clamp(var1.y, var10, var12);
         double var18 = clamp(var1.z, var6, var8);
         return Math.sqrt((var1.x - var14) * (var1.x - var14) + (var1.y - var16) * (var1.y - var16) + (var1.z - var18) * (var1.z - var18));
      }
   }

   private static double distanceToPath(List<double[]> var0, Vec3 var1) {
      if (var0 != null && !var0.isEmpty()) {
         if (var0.size() == 1) {
            return var1.distanceTo(vec((double[])var0.get(0)));
         } else {
            double var2 = Double.MAX_VALUE;

            for (int var4 = 0; var4 + 1 < var0.size(); var4++) {
               var2 = Math.min(var2, distanceToSegment(var1, vec((double[])var0.get(var4)), vec((double[])var0.get(var4 + 1))));
            }

            return var2;
         }
      } else {
         return Double.MAX_VALUE;
      }
   }

   private static double distanceToSegment(Vec3 var0, Vec3 var1, Vec3 var2) {
      Vec3 var3 = var2.subtract(var1);
      double var4 = var3.lengthSqr();
      if (var4 < 1.0E-9) {
         return var0.distanceTo(var1);
      } else {
         double var6 = var0.subtract(var1).dot(var3) / var4;
         var6 = clamp(var6, 0.0, 1.0);
         return var0.distanceTo(var1.add(var3.scale(var6)));
      }
   }

   private static Vec3 vec(double[] var0) {
      return new Vec3(var0[0], var0[1], var0[2]);
   }

   private static double clamp(double var0, double var2, double var4) {
      return var0 < var2 ? var2 : (var0 > var4 ? var4 : var0);
   }
}
