package dev.bustling;

import java.util.List;
import net.minecraft.world.phys.Vec3;

final class LayoutSegments {
   private static final PlannerDashes.Range WHOLE = new PlannerDashes.Range(0.0, 1.0);

   private LayoutSegments() {
   }

   static List<double[]> contour(CrowdData.Emitter var0) {
      List var1 = var0.isLine() ? NodeGeometry.path(var0) : NodeGeometry.polygon(var0);
      return var1 == null ? NodeGeometry.controls(var0) : var1;
   }

   private static int segmentCount(CrowdData.Emitter var0, List<double[]> var1) {
      return var1.size() - (!var0.isLine() && !NodeGeometry.openBoundary(var0) ? 0 : 1);
   }

   static LayoutSegments.Hit nearest(CrowdData.Emitter var0, double var1, double var3) {
      return nearest(var0, var1, var3, Double.POSITIVE_INFINITY);
   }

   static PlannerDashes.Range below(double[] var0, double[] var1, double var2) {
      if (var0[1] <= var2 && var1[1] <= var2) {
         return WHOLE;
      } else {
         return var0[1] > var2 && var1[1] > var2 ? null : PlannerDashes.clipHeight(WHOLE, var0[1], var1[1], Double.NEGATIVE_INFINITY, var2);
      }
   }

   static LayoutSegments.Hit nearest(CrowdData.Emitter var0, double var1, double var3, double var5) {
      return nearest(var0, var1, var3, Double.NEGATIVE_INFINITY, var5);
   }

   static LayoutSegments.Hit nearest(CrowdData.Emitter var0, double var1, double var3, double var5, double var7) {
      List var9 = contour(var0);
      if (var9.size() < 2) {
         return null;
      } else {
         LayoutSegments.Hit var10 = null;

         for (int var11 = 0; var11 < segmentCount(var0, var9); var11++) {
            double[] var12 = (double[])var9.get(var11);
            double[] var13 = (double[])var9.get((var11 + 1) % var9.size());
            PlannerDashes.Range var14 = var5 == Double.NEGATIVE_INFINITY
               ? below(var12, var13, var7)
               : PlannerDashes.clipHeight(WHOLE, var12[1], var13[1], var5, var7);
            if (var14 != null) {
               double var15 = var13[0] - var12[0];
               double var17 = var13[2] - var12[2];
               double var19 = var15 * var15 + var17 * var17;
               if (!(var19 < 1.0E-8)) {
                  double var21 = Compat1201.clamp(((var1 - var12[0]) * var15 + (var3 - var12[2]) * var17) / var19, var14.start(), var14.end());
                  double var23 = var12[0] + var15 * var21;
                  double var25 = var12[2] + var17 * var21;
                  double var27 = var12[1] + (var13[1] - var12[1]) * var21;
                  double var29 = var1 - var23;
                  double var31 = var3 - var25;
                  double var33 = var29 * var29 + var31 * var31;
                  if (var10 == null || var33 < var10.distanceSquared || var33 == var10.distanceSquared && var27 > var10.y) {
                     var10 = new LayoutSegments.Hit(NodeGeometry.controlEdge(var9, var11), var23, var27, var25, var33, 0.0);
                  }
               }
            }
         }

         return var10;
      }
   }

   static LayoutSegments.Hit aim(CrowdData.Emitter var0, Vec3 var1, Vec3 var2, double var3, double var5) {
      List var7 = contour(var0);
      if (var7.size() < 2) {
         return null;
      } else {
         LayoutSegments.Hit var8 = null;
         double var9 = Double.POSITIVE_INFINITY;
         double var11 = var5 * var5;

         for (int var13 = 0; var13 < segmentCount(var0, var7); var13++) {
            double[] var14 = (double[])var7.get(var13);
            double[] var15 = (double[])var7.get((var13 + 1) % var7.size());
            double var16 = var14[0] - var1.x;
            double var18 = var14[1] + 0.08 - var1.y;
            double var20 = var14[2] - var1.z;
            double var22 = var15[0] - var14[0];
            double var24 = var15[1] - var14[1];
            double var26 = var15[2] - var14[2];
            double var28 = var2.x * var16 + var2.y * var18 + var2.z * var20;
            double var30 = var2.x * var22 + var2.y * var24 + var2.z * var26;
            double var32 = var28 + var30;
            if (!(Math.max(var28, var32) <= 0.0) && !(Math.min(var28, var32) > var3)) {
               double var34 = 0.0;
               double var36 = 1.0;
               if (var30 > 0.0) {
                  var34 = Math.max(0.0, -var28 / var30);
                  var36 = Math.min(1.0, (var3 - var28) / var30);
               } else if (var30 < 0.0) {
                  var34 = Math.max(0.0, (var3 - var28) / var30);
                  var36 = Math.min(1.0, -var28 / var30);
               }

               double var38 = var22 * var22 + var24 * var24 + var26 * var26 - var30 * var30;
               double var40 = var38 > 1.0E-8
                  ? Compat1201.clamp((var28 * var30 - var16 * var22 - var18 * var24 - var20 * var26) / var38, var34, var36)
                  : (var30 >= 0.0 ? var34 : var36);
               double var42 = var28 + var30 * var40;
               double var44 = var16 + var22 * var40 - var2.x * var42;
               double var46 = var18 + var24 * var40 - var2.y * var42;
               double var48 = var20 + var26 * var40 - var2.z * var42;
               double var50 = var44 * var44 + var46 * var46 + var48 * var48;
               double var52 = var50 + var42 * 1.0E-5;
               if (var50 <= var11 && var52 < var9) {
                  var9 = var52;
                  var8 = new LayoutSegments.Hit(
                     NodeGeometry.controlEdge(var7, var13), var14[0] + var22 * var40, var14[1] + var24 * var40, var14[2] + var26 * var40, var50, var42
                  );
               }
            }
         }

         return var8;
      }
   }

   record Hit(int edge, double x, double y, double z, double distanceSquared, double depth) {
      double[] point() {
         return new double[]{this.x, this.y, this.z};
      }
   }
}
