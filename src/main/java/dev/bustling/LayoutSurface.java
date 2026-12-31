package dev.bustling;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.phys.Vec3;

final class LayoutSurface {
   private static final Map<CrowdData.Emitter, LayoutSurface.Surface> SURFACES = new WeakHashMap<>();

   private LayoutSurface() {
   }

   static void bounds(CrowdData.Emitter var0) {
      double[] var1 = Compat1201.first(var0.polygon);
      var0.a = (double[])var1.clone();
      var0.b = (double[])var1.clone();

      for (double[] var2 : var0.polygon) {
         for (int var4 = 0; var4 < 3; var4++) {
            var0.a[var4] = Math.min(var0.a[var4], var2[var4]);
            var0.b[var4] = Math.max(var0.b[var4], var2[var4]);
         }
      }
   }

   static double height(CrowdData.Emitter var0, double var1, double var3) {
      if (var0.isLine() || var0.polygon != null && !var0.polygon.isEmpty()) {
         if (!var0.isLine() && !NodeGeometry.openBoundary(var0)) {
            List var5 = NodeGeometry.polygon(var0);
            LayoutSurface.Surface var6 = SURFACES.get(var0);
            if (var6 == null || var6.nodes != var5) {
               var6 = new LayoutSurface.Surface(var5, triangulatePolygon(var5));
               SURFACES.put(var0, var6);
            }

            for (int[] var7 : var6.triangles) {
               double[] var9 = (double[])var5.get(var7[0]);
               double[] var10 = (double[])var5.get(var7[1]);
               double[] var11 = (double[])var5.get(var7[2]);
               double var12 = cross(var10[0] - var9[0], var10[2] - var9[2], var11[0] - var9[0], var11[2] - var9[2]);
               if (!(Math.abs(var12) < 1.0E-9)) {
                  double var14 = cross(var1 - var9[0], var3 - var9[2], var11[0] - var9[0], var11[2] - var9[2]) / var12;
                  double var16 = cross(var10[0] - var9[0], var10[2] - var9[2], var1 - var9[0], var3 - var9[2]) / var12;
                  if (var14 >= -1.0E-8 && var16 >= -1.0E-8 && var14 + var16 <= 1.00000001) {
                     return var9[1] + var14 * (var10[1] - var9[1]) + var16 * (var11[1] - var9[1]);
                  }
               }
            }
         }

         LayoutSegments.Hit var18 = LayoutSegments.nearest(var0, var1, var3);
         return var18 == null ? var0.a[1] : var18.y();
      } else {
         return var0.a[1];
      }
   }

   static double hitDistance(CrowdData.Emitter var0, Vec3 var1, boolean var2) {
      if (!var0.isLine() && !NodeGeometry.openBoundary(var0)) {
         boolean var8 = CrowdBounds.inside(var0, var1.x, var1.z, 0.0);
         double var9 = 0.0;
         if (!var8) {
            LayoutSegments.Hit var10 = LayoutSegments.nearest(var0, var1.x, var1.z);
            if (var10 == null) {
               return Double.POSITIVE_INFINITY;
            }

            var9 = Math.sqrt(var10.distanceSquared());
         }

         return hitDistance(var9, var1.y - height(var0, var1.x, var1.z), var2);
      } else {
         LayoutSegments.Hit var3 = LayoutSegments.nearest(var0, var1.x, var1.z);
         if (var3 == null) {
            return Double.POSITIVE_INFINITY;
         } else {
            double var4 = var0.isLine() ? Math.max(0.5, var0.width) * 0.5 : 0.0;
            double var6 = Math.max(0.0, Math.sqrt(var3.distanceSquared()) - var4);
            return hitDistance(var6, var1.y - var3.y(), var2);
         }
      }
   }

   private static double hitDistance(double var0, double var2, boolean var4) {
      return !(var0 > (var4 ? 1.25 : 1.0E-6)) && !(Math.abs(var2) > (var4 ? 1.25 : 1.75)) ? Math.hypot(var0, var2) : Double.POSITIVE_INFINITY;
   }

   static boolean previewFar(Vec3 var0, CrowdData.Emitter var1) {
      double var2 = axisGap(var0.x, var1.a[0], var1.b[0]);
      double var4 = axisGap(var0.y, var1.a[1], var1.b[1]);
      double var6 = axisGap(var0.z, var1.a[2], var1.b[2]);
      return var2 * var2 + var4 * var4 + var6 * var6 > 16384.0;
   }

   private static double axisGap(double var0, double var2, double var4) {
      return Math.max(0.0, Math.max(Math.min(var2, var4) - var0, var0 - Math.max(var2, var4)));
   }

   static float renderHeight(double[] var0) {
      return (float)(var0[1] + 0.04);
   }

   private static List<int[]> triangulatePolygon(List<double[]> var0) {
      ArrayList var1 = new ArrayList();
      int var2 = var0 == null ? 0 : var0.size();
      if (var2 < 3) {
         return var1;
      } else {
         ArrayList var3 = new ArrayList(var2);
         double var4 = 0.0;

         for (int var6 = 0; var6 < var2; var6++) {
            var3.add(var6);
            double[] var7 = (double[])var0.get(var6);
            double[] var8 = (double[])var0.get((var6 + 1) % var2);
            var4 += var7[0] * var8[2] - var8[0] * var7[2];
         }

         double var21 = var4 >= 0.0 ? 1.0 : -1.0;

         label72:
         while (var3.size() > 3) {
            boolean var22 = false;
            int var9 = var3.size();

            for (int var10 = 0; var10 < var9; var10++) {
               int var11 = (Integer)var3.get((var10 + var9 - 1) % var9);
               int var12 = (Integer)var3.get(var10);
               int var13 = (Integer)var3.get((var10 + 1) % var9);
               double[] var14 = (double[])var0.get(var11);
               double[] var15 = (double[])var0.get(var12);
               double[] var16 = (double[])var0.get(var13);
               if (!(var21 * cross(var15[0] - var14[0], var15[2] - var14[2], var16[0] - var15[0], var16[2] - var15[2]) <= 1.0E-9)) {
                  boolean var17 = true;

                  for (int var18 = 0; var18 < var9; var18++) {
                     int var19 = (Integer)var3.get(var18);
                     if (var19 != var11 && var19 != var12 && var19 != var13) {
                        double[] var20 = (double[])var0.get(var19);
                        if (pointInTriangleXZ(var20[0], var20[2], var14, var15, var16, var21)) {
                           var17 = false;
                           break;
                        }
                     }
                  }

                  if (var17) {
                     var1.add(new int[]{var11, var12, var13});
                     var3.remove(var10);
                     var22 = true;
                     if (!var22) {
                        break label72;
                     }
                     continue label72;
                  }
               }
            }
            break;
         }

         if (var3.size() == 3) {
            var1.add(new int[]{(Integer)var3.get(0), (Integer)var3.get(1), (Integer)var3.get(2)});
         }

         return var1;
      }
   }

   private static boolean pointInTriangleXZ(double var0, double var2, double[] var4, double[] var5, double[] var6, double var7) {
      return var7 * cross(var5[0] - var4[0], var5[2] - var4[2], var0 - var4[0], var2 - var4[2]) >= -1.0E-9
         && var7 * cross(var6[0] - var5[0], var6[2] - var5[2], var0 - var5[0], var2 - var5[2]) >= -1.0E-9
         && var7 * cross(var4[0] - var6[0], var4[2] - var6[2], var0 - var6[0], var2 - var6[2]) >= -1.0E-9;
   }

   private static double cross(double var0, double var2, double var4, double var6) {
      return var0 * var6 - var2 * var4;
   }

   private record Surface(List<double[]> nodes, List<int[]> triangles) {
   }
}
