package dev.bustling;

import java.util.List;

public final class CrowdBounds {
   private CrowdBounds() {
   }

   public static boolean polygon(CrowdData.Emitter var0) {
      return NodeGeometry.polygon(var0) != null && NodeGeometry.polygon(var0).size() >= 3;
   }

   private static double margin(double var0) {
      return var0 > 0.0 ? var0 + 0.015 : 0.0;
   }

   public static double seg(double var0, double var2, double[] var4, double[] var5) {
      double var6 = var5[0] - var4[0];
      double var8 = var5[2] - var4[2];
      double var10 = var6 * var6 + var8 * var8;
      double var12 = var10 < 1.0E-12 ? 0.0 : Math.max(0.0, Math.min(1.0, ((var0 - var4[0]) * var6 + (var2 - var4[2]) * var8) / var10));
      return Math.hypot(var0 - var4[0] - var12 * var6, var2 - var4[2] - var12 * var8);
   }

   public static double edgeDistance(List<double[]> var0, double var1, double var3) {
      double var5 = Double.POSITIVE_INFINITY;

      for (int var7 = 0; var7 < var0.size(); var7++) {
         var5 = Math.min(var5, seg(var1, var3, (double[])var0.get(var7), (double[])var0.get((var7 + 1) % var0.size())));
      }

      return var5;
   }

   public static boolean point(List<double[]> var0, double var1, double var3) {
      if (edgeDistance(var0, var1, var3) < 1.0E-9) {
         return true;
      } else {
         boolean var5 = false;
         int var6 = 0;

         for (int var7 = var0.size() - 1; var6 < var0.size(); var7 = var6++) {
            double[] var8 = (double[])var0.get(var6);
            double[] var9 = (double[])var0.get(var7);
            if (var8[2] > var3 != var9[2] > var3 && var1 < (var9[0] - var8[0]) * (var3 - var8[2]) / (var9[2] - var8[2]) + var8[0]) {
               var5 = !var5;
            }
         }

         return var5;
      }
   }

   private static double pathDistance(CrowdData.Emitter var0, double var1, double var3) {
      double var5 = Double.POSITIVE_INFINITY;
      if (NodeGeometry.path(var0) == null) {
         return var5;
      } else {
         for (int var7 = 1; var7 < NodeGeometry.path(var0).size(); var7++) {
            var5 = Math.min(var5, seg(var1, var3, NodeGeometry.path(var0).get(var7 - 1), NodeGeometry.path(var0).get(var7)));
         }

         return var5;
      }
   }

   public static boolean inside(CrowdData.Emitter var0, double var1, double var3, double var5) {
      if (NodeGeometry.openBoundary(var0)) {
         return false;
      } else {
         double var7 = margin(var5);
         if (DiffuserData.isDiffuser(var0)) {
            return Math.hypot(var1 - var0.a[0], var3 - var0.a[2]) + var7 <= var0.diffuserRadius + 1.0E-9;
         } else if (polygon(var0)) {
            return point(NodeGeometry.polygon(var0), var1, var3) && edgeDistance(NodeGeometry.polygon(var0), var1, var3) + 1.0E-8 >= var7;
         } else {
            return var0.isLine()
               ? pathDistance(var0, var1, var3) <= Math.max(0.0, Math.max(0.5, var0.width) * 0.5 - var7) + 1.0E-9
               : var1 >= Math.min(var0.a[0], var0.b[0]) + var7 - 1.0E-9
                  && var1 <= Math.max(var0.a[0], var0.b[0]) - var7 + 1.0E-9
                  && var3 >= Math.min(var0.a[2], var0.b[2]) + var7 - 1.0E-9
                  && var3 <= Math.max(var0.a[2], var0.b[2]) - var7 + 1.0E-9;
         }
      }
   }

   private static double cross(double var0, double var2, double var4, double var6) {
      return var0 * var6 - var2 * var4;
   }

   private static boolean intersection(double[] var0, double[] var1, double[] var2, double[] var3) {
      double var4 = cross(var1[0] - var0[0], var1[2] - var0[2], var2[0] - var0[0], var2[2] - var0[2]);
      double var6 = cross(var1[0] - var0[0], var1[2] - var0[2], var3[0] - var0[0], var3[2] - var0[2]);
      double var8 = cross(var3[0] - var2[0], var3[2] - var2[2], var0[0] - var2[0], var0[2] - var2[2]);
      double var10 = cross(var3[0] - var2[0], var3[2] - var2[2], var1[0] - var2[0], var1[2] - var2[2]);
      return var4 * var6 <= 1.0E-12
         && var8 * var10 <= 1.0E-12
         && Math.max(Math.min(var0[0], var1[0]), Math.min(var2[0], var3[0])) <= Math.min(Math.max(var0[0], var1[0]), Math.max(var2[0], var3[0])) + 1.0E-9
         && Math.max(Math.min(var0[2], var1[2]), Math.min(var2[2], var3[2])) <= Math.min(Math.max(var0[2], var1[2]), Math.max(var2[2], var3[2])) + 1.0E-9;
   }

   public static boolean segment(CrowdData.Emitter var0, double var1, double var3, double var5, double var7, double var9) {
      if (NodeGeometry.openBoundary(var0)) {
         return false;
      } else if (inside(var0, var1, var3, var9) && inside(var0, var5, var7, var9)) {
         if (polygon(var0)) {
            double[] var11 = new double[]{var1, 0.0, var3};
            double[] var12 = new double[]{var5, 0.0, var7};
            double var13 = margin(var9);

            for (int var15 = 0; var15 < NodeGeometry.polygon(var0).size(); var15++) {
               double[] var16 = NodeGeometry.polygon(var0).get(var15);
               double[] var17 = NodeGeometry.polygon(var0).get((var15 + 1) % NodeGeometry.polygon(var0).size());
               if (intersection(var11, var12, var16, var17)) {
                  return false;
               }

               double var18 = Math.min(
                  Math.min(seg(var1, var3, var16, var17), seg(var5, var7, var16, var17)),
                  Math.min(seg(var16[0], var16[2], var11, var12), seg(var17[0], var17[2], var11, var12))
               );
               if (var18 + 1.0E-8 < var13) {
                  return false;
               }
            }

            return true;
         } else {
            return !var0.isLine() ? true : tube(var0, var1, var3, var5, var7, Math.max(0.0, Math.max(0.5, var0.width) * 0.5 - margin(var9)), 0);
         }
      } else {
         return false;
      }
   }

   private static boolean tube(CrowdData.Emitter var0, double var1, double var3, double var5, double var7, double var9, int var11) {
      if (var11 == 0) {
         for (int var12 = 1; var12 < NodeGeometry.path(var0).size(); var12++) {
            if (seg(var1, var3, NodeGeometry.path(var0).get(var12 - 1), NodeGeometry.path(var0).get(var12)) <= var9 + 1.0E-9
               && seg(var5, var7, NodeGeometry.path(var0).get(var12 - 1), NodeGeometry.path(var0).get(var12)) <= var9 + 1.0E-9) {
               return true;
            }
         }
      }

      double var20 = (var1 + var5) / 2.0;
      double var14 = (var3 + var7) / 2.0;
      double var16 = pathDistance(var0, var20, var14);
      double var18 = Math.hypot(var5 - var1, var7 - var3) * 0.5;
      if (var16 + var18 <= var9 + 1.0E-9) {
         return true;
      } else {
         return var16 > var9 + 1.0E-9 || var11 >= 12
            ? false
            : tube(var0, var1, var3, var20, var14, var9, var11 + 1) && tube(var0, var20, var14, var5, var7, var9, var11 + 1);
      }
   }

   public static double[] project(CrowdData.Emitter var0, double var1, double var3, double var5) {
      if (NodeGeometry.openBoundary(var0)) {
         return null;
      } else if (inside(var0, var1, var3, var5)) {
         return new double[]{var1, var3};
      } else {
         double var7 = margin(var5);
         if (DiffuserData.isDiffuser(var0)) {
            double var43 = var1 - var0.a[0];
            double var45 = var3 - var0.a[2];
            double var47 = Math.hypot(var43, var45);
            double var49 = var0.diffuserRadius - var7;
            return var49 < 0.0 ? null : new double[]{var0.a[0] + var43 * var49 / var47, var0.a[2] + var45 * var49 / var47};
         } else if (!polygon(var0) && !var0.isLine()) {
            double var42 = Math.min(var0.a[0], var0.b[0]) + var7;
            double var44 = Math.max(var0.a[0], var0.b[0]) - var7;
            double var46 = Math.min(var0.a[2], var0.b[2]) + var7;
            double var48 = Math.max(var0.a[2], var0.b[2]) - var7;
            return var42 <= var44 && var46 <= var48 ? new double[]{Math.max(var42, Math.min(var44, var1)), Math.max(var46, Math.min(var48, var3))} : null;
         } else {
            List var9 = polygon(var0) ? NodeGeometry.polygon(var0) : NodeGeometry.path(var0);
            if (var9 != null && var9.size() >= 2) {
               double[] var10 = null;
               double var11 = Double.POSITIVE_INFINITY;
               int var13 = polygon(var0) ? var9.size() : var9.size() - 1;

               for (int var14 = 0; var14 < var13; var14++) {
                  double[] var15 = (double[])var9.get(var14);
                  double[] var16 = (double[])var9.get((var14 + 1) % var9.size());
                  double var17 = var16[0] - var15[0];
                  double var19 = var16[2] - var15[2];
                  double var21 = Math.hypot(var17, var19);
                  if (!(var21 < 1.0E-8)) {
                     double var23 = Math.max(0.0, Math.min(1.0, ((var1 - var15[0]) * var17 + (var3 - var15[2]) * var19) / (var21 * var21)));
                     double var25 = var15[0] + var23 * var17;
                     double var27 = var15[2] + var23 * var19;
                     if (!polygon(var0)) {
                        double var50 = var1 - var25;
                        double var51 = var3 - var27;
                        double var52 = Math.hypot(var50, var51);
                        double var53 = Math.max(0.0, Math.max(0.5, var0.width) * 0.5 - var7 - 0.001);
                        if (var52 > 1.0E-8) {
                           var25 += var50 / var52 * Math.min(var53, var52);
                           var27 += var51 / var52 * Math.min(var53, var52);
                        }

                        if (inside(var0, var25, var27, var5) && Math.hypot(var25 - var1, var27 - var3) < var11) {
                           var10 = new double[]{var25, var27};
                           var11 = Math.hypot(var25 - var1, var27 - var3);
                        }
                     } else {
                        double[] var33;
                        for (double var29 : var33 = new double[]{var23, 0.25, 0.5, 0.75}) {
                           int[] var37;
                           for (int var34 : var37 = new int[]{-1, 1}) {
                              double var38 = var15[0] + var29 * var17 - var34 * var19 / var21 * (var7 + 0.002);
                              double var40 = var15[2] + var29 * var19 + var34 * var17 / var21 * (var7 + 0.002);
                              if (inside(var0, var38, var40, var5) && Math.hypot(var38 - var1, var40 - var3) < var11) {
                                 var10 = new double[]{var38, var40};
                                 var11 = Math.hypot(var38 - var1, var40 - var3);
                              }
                           }
                        }
                     }
                  }
               }

               return var10;
            } else {
               return null;
            }
         }
      }
   }

   public static double area(List<double[]> var0) {
      double var1 = 0.0;

      for (int var3 = 0; var3 < var0.size(); var3++) {
         double[] var4 = (double[])var0.get(var3);
         double[] var5 = (double[])var0.get((var3 + 1) % var0.size());
         var1 += var4[0] * var5[2] - var5[0] * var4[2];
      }

      return Math.abs(var1) * 0.5;
   }

   public static boolean validPolygon(List<double[]> var0) {
      if (var0 != null && var0.size() >= 3 && var0.size() <= 64) {
         for (double[] var1 : var0) {
            if (var1 == null || var1.length < 3 || !Double.isFinite(var1[0]) || !Double.isFinite(var1[1]) || !Double.isFinite(var1[2])) {
               return false;
            }
         }

         if (area(var0) < 0.25) {
            return false;
         } else {
            for (int var5 = 0; var5 < var0.size(); var5++) {
               double[] var6 = (double[])var0.get(var5);
               double[] var3 = (double[])var0.get((var5 + 1) % var0.size());
               if (var6 == null
                  || var6.length < 3
                  || !Double.isFinite(var6[0])
                  || !Double.isFinite(var6[1])
                  || !Double.isFinite(var6[2])
                  || Math.hypot(var6[0] - var3[0], var6[2] - var3[2]) < 0.1) {
                  return false;
               }

               for (int var4 = var5 + 1; var4 < var0.size(); var4++) {
                  if (var4 != var5 + 1
                     && (var5 != 0 || var4 != var0.size() - 1)
                     && intersection(var6, var3, (double[])var0.get(var4), (double[])var0.get((var4 + 1) % var0.size()))) {
                     return false;
                  }
               }
            }

            return true;
         }
      } else {
         return false;
      }
   }

   public static void density(CrowdData.Emitter var0) {
      if (DiffuserData.isDiffuser(var0)) {
         DiffuserData.refresh(var0);
      } else {
         double var1;
         if (var0.isLine()) {
            double var3 = 0.0;

            for (int var5 = 1; var5 < NodeGeometry.path(var0).size(); var5++) {
               double[] var6 = NodeGeometry.path(var0).get(var5 - 1);
               double[] var7 = NodeGeometry.path(var0).get(var5);
               var3 += Math.sqrt(
                  (var6[0] - var7[0]) * (var6[0] - var7[0]) + (var6[1] - var7[1]) * (var6[1] - var7[1]) + (var6[2] - var7[2]) * (var6[2] - var7[2])
               );
            }

            var1 = Math.max(1L, Math.round(var3 / 16.0));
         } else if (polygon(var0)) {
            var1 = Math.max(1.0, Math.ceil(area(NodeGeometry.polygon(var0)) / 256.0));
         } else {
            var1 = Math.max(1.0, Math.ceil(Math.abs(var0.b[0] - var0.a[0]) / 16.0)) * Math.max(1.0, Math.ceil(Math.abs(var0.b[2] - var0.a[2]) / 16.0));
         }

         var0.density = Math.max(0, Math.min(200, var0.density));
         var0.count = (int)Math.max(0.0, Math.min(20000.0, var0.density * var1));
      }
   }
}
