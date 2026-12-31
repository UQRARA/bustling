package dev.bustling;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.level.Level;

final class InvertedZones {
   private static final List<InvertedZones.Zone> ZONES = new ArrayList<>();
   private static Level world;
   private static long revision = Long.MIN_VALUE;
   private static final double VERTICAL_TOLERANCE = 2.5;

   private InvertedZones() {
   }

   static void clear() {
      ZONES.clear();
      world = null;
      revision = Long.MIN_VALUE;
   }

   static List<InvertedZones.Zone> buildZones(String var0, List<CrowdData.Emitter> var1) {
      if (var0 != null && var1 != null && !var1.isEmpty()) {
         ArrayList var2 = new ArrayList();

         for (CrowdData.Emitter var3 : var1) {
            if (isInvertedZone(var3) && var3.subLevel == null && (var3.dim == null || var3.dim.isBlank() || var0.equals(var3.dim))) {
               List var5 = NodeGeometry.polygon(var3);
               if (var5 != null && var5.size() >= 3) {
                  var2.add(new InvertedZones.Zone(var3, var5));
               }
            }
         }

         return var2.isEmpty() ? List.of() : List.copyOf(var2);
      } else {
         return List.of();
      }
   }

   static InvertedZones.Zone zoneAt(List<InvertedZones.Zone> var0, CrowdData.Emitter var1, double var2, double var4, double var6, double var8) {
      if (var0 != null && !var0.isEmpty() && (var1 == null || var1.subLevel == null)) {
         InvertedZones.Zone var10 = null;
         double var11 = 0.0;

         for (InvertedZones.Zone var13 : var0) {
            if (var1 == null || var1.dim == null || var13.dimension == null || var1.dim.equals(var13.dimension)) {
               double var15 = penetrationDepth(var13, var2, var6, var8);
               if (var15 > var11 && matchesHeight(var13, var2, var4, var6)) {
                  var11 = var15;
                  var10 = var13;
               }
            }
         }

         return var10;
      } else {
         return null;
      }
   }

   static boolean blocksMovement(List<InvertedZones.Zone> var0, CrowdData.Emitter var1, double var2, double var4, double var6, double var8) {
      return zoneAt(var0, var1, var2, var4, var6, var8) != null;
   }

   static void refresh(Level var0, long var1) {
      if (var0 != world || revision != var1) {
         clear();
         world = var0;
         revision = var1;
         if (var0 != null) {
            ZONES.addAll(buildZones(var0.dimension().location().toString(), CrowdData.EMITTERS));
         }
      }
   }

   static boolean isInvertedZone(CrowdData.Emitter var0) {
      return var0 != null && var0.enabled && !var0.isLine() && !NodeGeometry.openBoundary(var0) && NodeGeometry.inverted(var0);
   }

   private static boolean matchesHeight(InvertedZones.Zone var0, double var1, double var3, double var5) {
      if (!(var3 < var0.minY - 2.5) && !(var3 > var0.maxY + 2.5)) {
         double var7 = LayoutSurface.height(var0.row, var1, var5);
         return !Double.isFinite(var7) || Math.abs(var3 - var7) <= 3.5;
      } else {
         return false;
      }
   }

   static double penetrationDepth(InvertedZones.Zone var0, double var1, double var3, double var5) {
      if (!(var1 + var5 < var0.minX) && !(var1 - var5 > var0.maxX) && !(var3 + var5 < var0.minZ) && !(var3 - var5 > var0.maxZ)) {
         double var7 = edgeDistance(var0.contour, var1, var3);
         return pointInPolygon(var0.contour, var1, var3) ? var7 + var5 : Math.max(0.0, var5 - var7);
      } else {
         return 0.0;
      }
   }

   private static boolean pointInPolygon(List<double[]> var0, double var1, double var3) {
      boolean var5 = false;
      int var6 = var0.size();
      int var7 = 0;

      for (int var8 = var6 - 1; var7 < var6; var8 = var7++) {
         double[] var9 = (double[])var0.get(var7);
         double[] var10 = (double[])var0.get(var8);
         if (var9[2] > var3 != var10[2] > var3 && var1 < (var10[0] - var9[0]) * (var3 - var9[2]) / (var10[2] - var9[2]) + var9[0]) {
            var5 = !var5;
         }
      }

      return var5;
   }

   private static double edgeDistance(List<double[]> var0, double var1, double var3) {
      double var5 = Double.POSITIVE_INFINITY;
      int var7 = var0.size();

      for (int var8 = 0; var8 < var7; var8++) {
         double[] var9 = (double[])var0.get(var8);
         double[] var10 = (double[])var0.get((var8 + 1) % var7);
         double var11 = var10[0] - var9[0];
         double var13 = var10[2] - var9[2];
         double var15 = var11 * var11 + var13 * var13;
         double var17 = var15 < 1.0E-8 ? 0.0 : Compat1201.clamp(((var1 - var9[0]) * var11 + (var3 - var9[2]) * var13) / var15, 0.0, 1.0);
         var5 = Math.min(var5, Math.hypot(var1 - (var9[0] + var17 * var11), var3 - (var9[2] + var17 * var13)));
      }

      return var5;
   }

   static InvertedZones.Zone zoneAt(CrowdData.Emitter var0, double var1, double var3, double var5, double var7) {
      if (!ZONES.isEmpty() && (var0 == null || var0.subLevel == null)) {
         InvertedZones.Zone var9 = null;
         double var10 = 0.0;

         for (InvertedZones.Zone var12 : ZONES) {
            if (var0 == null || var0.dim == null || var12.dimension == null || var0.dim.equals(var12.dimension)) {
               double var14 = penetrationDepth(var12, var1, var5, var7);
               if (var14 > var10 && matchesHeight(var12, var1, var3, var5)) {
                  var10 = var14;
                  var9 = var12;
               }
            }
         }

         return var9;
      } else {
         return null;
      }
   }

   static boolean inside(CrowdData.Emitter var0, double var1, double var3, double var5, double var7) {
      return zoneAt(var0, var1, var3, var5, var7) != null;
   }

   static boolean nearby(CrowdData.Emitter var0, double var1, double var3, double var5, double var7) {
      return zoneAt(var0, var1, var3, var5, var7) != null;
   }

   static boolean blocksSpawn(CrowdData.Emitter var0, double var1, double var3, double var5, double var7) {
      return zoneAt(var0, var1, var3, var5, var7 + 0.2) != null;
   }

   static boolean blocksStep(CrowdData.Emitter var0, double var1, double var3, double var5, double var7, double var9, double var11) {
      return blocksStep(ZONES, var0, var1, var3, var5, var7, var9, var11);
   }

   static boolean blocksStep(
      List<InvertedZones.Zone> var0, CrowdData.Emitter var1, double var2, double var4, double var6, double var8, double var10, double var12
   ) {
      if (var0 != null && !var0.isEmpty() && (var1 == null || var1.subLevel == null)) {
         double var14 = (var2 + var8) * 0.5;
         double var16 = (var6 + var10) * 0.5;

         for (InvertedZones.Zone var18 : var0) {
            if ((var1 == null || var1.dim == null || var18.dimension == null || var1.dim.equals(var18.dimension))
               && (matchesHeight(var18, var8, var4, var10) || matchesHeight(var18, var2, var4, var6))) {
               double var20 = penetrationDepth(var18, var8, var10, var12);
               double var22 = penetrationDepth(var18, var14, var16, var12);
               double var24 = Math.max(var20, var22);
               if (!(var24 <= 0.0)) {
                  double var26 = penetrationDepth(var18, var2, var6, var12);
                  if (var26 <= 0.0 || var20 >= var26 - 0.002) {
                     return true;
                  }
               }
            }
         }

         return false;
      } else {
         return false;
      }
   }

   static double outwardHeading(InvertedZones.Zone var0, double var1, double var3, int var5) {
      double var6 = Double.POSITIVE_INFINITY;
      double var8 = 0.0;
      double var10 = 0.0;
      int var12 = var0.contour.size();

      for (int var13 = 0; var13 < var12; var13++) {
         double[] var14 = var0.contour.get(var13);
         double[] var15 = var0.contour.get((var13 + 1) % var12);
         double var16 = var15[0] - var14[0];
         double var18 = var15[2] - var14[2];
         double var20 = var16 * var16 + var18 * var18;
         if (!(var20 < 1.0E-8)) {
            double var22 = Compat1201.clamp(((var1 - var14[0]) * var16 + (var3 - var14[2]) * var18) / var20, 0.0, 1.0);
            double var24 = var14[0] + var22 * var16;
            double var26 = var14[2] + var22 * var18;
            double var28 = var24 - var1;
            double var30 = var26 - var3;
            double var32 = Math.hypot(var28, var30);
            if (var32 < var6) {
               var6 = var32;
               if (var32 > 1.0E-5) {
                  boolean var34 = pointInPolygon(var0.contour, var1, var3);
                  double var35 = var34 ? 1.0 : -1.0;
                  var8 = var28 / var32 * var35;
                  var10 = var30 / var32 * var35;
               } else {
                  double var40 = Math.sqrt(var20);
                  double var36 = var18 / var40;
                  double var38 = -var16 / var40;
                  if (pointInPolygon(var0.contour, var24 + var36 * 0.05, var26 + var38 * 0.05)) {
                     var36 = -var36;
                     var38 = -var38;
                  }

                  var8 = var36;
                  var10 = var38;
               }
            }
         }
      }

      return Math.hypot(var8, var10) > 1.0E-5 ? Math.atan2(var8, var10) : var5 * 2.3999632297 % (Math.PI * 2);
   }

   static boolean blocksSegment(CrowdData.Emitter var0, double var1, double var3, double var5, double var7, double var9, double var11) {
      return blocksSegment(ZONES, var0, var1, var3, var5, var7, var9, var11);
   }

   static boolean blocksSegment(
      List<InvertedZones.Zone> var0, CrowdData.Emitter var1, double var2, double var4, double var6, double var8, double var10, double var12
   ) {
      if (var0 != null && !var0.isEmpty() && (var1 == null || var1.subLevel == null)) {
         double var14 = Math.hypot(var8 - var2, var10 - var6);
         int var16 = Math.max(2, (int)Math.ceil(var14 / 0.55));

         for (InvertedZones.Zone var17 : var0) {
            if ((var1 == null || var1.dim == null || var17.dimension == null || var1.dim.equals(var17.dimension))
               && (matchesHeight(var17, var2, var4, var6) || matchesHeight(var17, var8, var4, var10))) {
               double var19 = var12 + 0.05;
               double var21 = Math.min(var2, var8) - var19;
               double var23 = Math.max(var2, var8) + var19;
               double var25 = Math.min(var6, var10) - var19;
               double var27 = Math.max(var6, var10) + var19;
               if (!(var23 < var17.minX) && !(var21 > var17.maxX) && !(var27 < var17.minZ) && !(var25 > var17.maxZ)) {
                  for (int var29 = 1; var29 <= var16; var29++) {
                     double var30 = (double)var29 / var16;
                     double var32 = var2 + (var8 - var2) * var30;
                     double var34 = var6 + (var10 - var6) * var30;
                     if (penetrationDepth(var17, var32, var34, var12) > 0.0) {
                        return true;
                     }
                  }
               }
            }
         }

         return false;
      } else {
         return false;
      }
   }

   static Double avoidHeading(CrowdData.Emitter var0, double var1, double var3, double var5, double var7, double var9, double var11, int var13) {
      InvertedZones.Steering var14 = steer(var0, var1, var3, var5, var7, var9, var11, 0, var13);
      return var14 == null ? null : var14.heading();
   }

   static InvertedZones.Steering steer(
      CrowdData.Emitter var0, double var1, double var3, double var5, double var7, double var9, double var11, int var13, int var14
   ) {
      return steer(ZONES, var0, var1, var3, var5, var7, var9, var11, var13, var14);
   }

   static InvertedZones.Steering steer(
      List<InvertedZones.Zone> var0,
      CrowdData.Emitter var1,
      double var2,
      double var4,
      double var6,
      double var8,
      double var10,
      double var12,
      int var14,
      int var15
   ) {
      if (var0 != null && !var0.isEmpty() && (var1 == null || var1.subLevel == null)) {
         double var16 = Math.hypot(var10, var12);
         if (var16 < 1.0E-4) {
            return null;
         } else {
            double var18 = var10 / var16;
            double var20 = var12 / var16;
            double var22 = var8 + 0.45;
            InvertedZones.Zone var24 = null;

            double[] var29;
            for (double var25 : var29 = new double[]{0.35, 0.9, 1.55}) {
               double var30 = var2 + var18 * var25;
               double var32 = var6 + var20 * var25;

               for (InvertedZones.Zone var34 : var0) {
                  if ((var1 == null || var1.dim == null || var34.dimension == null || var1.dim.equals(var34.dimension))
                     && matchesHeight(var34, var30, var4, var32)
                     && penetrationDepth(var34, var30, var32, var22) > 0.0) {
                     var24 = var34;
                     break;
                  }
               }

               if (var24 != null) {
                  break;
               }
            }

            if (var24 == null) {
               return null;
            } else {
               double var48 = outwardHeading(var24, var2, var6, var15);
               double var49 = Math.sin(var48);
               double var50 = Math.cos(var48);
               double var31 = var18 * var49 + var20 * var50;
               if (var31 > 0.55 && penetrationDepth(var24, var2, var6, var8 + 0.15) <= 0.0) {
                  return null;
               } else {
                  double var33 = var20 * var49 - var18 * var50;
                  int var51 = var14 != 0 ? (var14 > 0 ? 1 : -1) : (Math.abs(var33) > 0.08 ? (var33 > 0.0 ? 1 : -1) : ((var15 & 1) == 0 ? 1 : -1));
                  if (var1 != null) {
                     double var36 = var8 + 0.65;
                     double var38 = var2 + (-var50 * var51 + var49 * 0.15) * var36;
                     double var40 = var6 + (var49 * var51 + var50 * 0.15) * var36;
                     boolean var42 = PathBranches.insideTravelArea(var1, var38, var40, var8) && !blocksMovement(var0, var1, var38, var4, var40, var8);
                     if (!var42) {
                        double var43 = var2 + (var50 * var51 + var49 * 0.15) * var36;
                        double var45 = var6 + (-var49 * var51 + var50 * 0.15) * var36;
                        boolean var47 = PathBranches.insideTravelArea(var1, var43, var45, var8) && !blocksMovement(var0, var1, var43, var4, var45, var8);
                        if (var47) {
                           var51 = -var51;
                        }
                     }
                  }

                  double var52 = penetrationDepth(var24, var2, var6, var8 + 0.25);
                  double var53 = var52 > 0.0 ? 0.35 : 0.08;
                  double var54 = -var50 * var51 + var49 * var53;
                  double var55 = var49 * var51 + var50 * var53;
                  return new InvertedZones.Steering(Math.atan2(var54, var55), var51);
               }
            }
         }
      } else {
         return null;
      }
   }

   static double[] escapePoint(CrowdData.Emitter var0, double var1, double var3, double var5, double var7) {
      return escapePoint(ZONES, var0, var1, var3, var5, var7);
   }

   static double[] escapePoint(List<InvertedZones.Zone> var0, CrowdData.Emitter var1, double var2, double var4, double var6, double var8) {
      InvertedZones.Zone var10 = zoneAt(var0, var1, var2, var4, var6, var8 + 0.25);
      if (var10 == null) {
         return new double[]{var2, var6};
      } else {
         double var11 = penetrationDepth(var10, var2, var6, var8 + 0.4);
         double var13 = outwardHeading(var10, var2, var6, 0);
         double var15 = var11 + 0.55;
         return new double[]{var2 + Math.sin(var13) * var15, var6 + Math.cos(var13) * var15};
      }
   }

   static List<double[]> diagonalStripesXZ(List<double[]> var0, double var1) {
      if (var0 != null && var0.size() >= 3 && !(var1 <= 0.05)) {
         double var3 = Double.POSITIVE_INFINITY;
         double var5 = Double.NEGATIVE_INFINITY;

         for (double[] var7 : var0) {
            double var9 = var7[0] - var7[2];
            var3 = Math.min(var3, var9);
            var5 = Math.max(var5, var9);
         }

         double var30 = var5 - var3;
         if (Double.isFinite(var30) && !(var30 < 1.0E-4)) {
            double var31 = Math.max(var1, var30 / 52.0);
            int var11 = var0.size();
            ArrayList var12 = new ArrayList();
            double[] var13 = new double[var11];

            for (double var14 = Math.floor(var3 / var31) * var31 + var31 * 0.5; var14 < var5; var14 += var31) {
               int var16 = 0;

               for (int var17 = 0; var17 < var11; var17++) {
                  double[] var18 = (double[])var0.get(var17);
                  double[] var19 = (double[])var0.get((var17 + 1) % var11);
                  double var20 = var18[0] - var18[2];
                  double var22 = var19[0] - var19[2];
                  if (var20 <= var14 && var22 > var14 || var22 <= var14 && var20 > var14) {
                     double var24 = (var14 - var20) / (var22 - var20);
                     double var26 = var18[0] + var24 * (var19[0] - var18[0]);
                     double var28 = var18[2] + var24 * (var19[2] - var18[2]);
                     var13[var16++] = var26 + var28;
                  }
               }

               if (var16 >= 2) {
                  Arrays.sort(var13, 0, var16);

                  for (int var32 = 0; var32 + 1 < var16; var32 += 2) {
                     double var33 = var13[var32];
                     double var34 = var13[var32 + 1];
                     if (!(var34 - var33 < 0.15)) {
                        double var35 = 0.5 * (var14 + var33);
                        double var36 = 0.5 * (var33 - var14);
                        double var37 = 0.5 * (var14 + var34);
                        double var38 = 0.5 * (var34 - var14);
                        var12.add(new double[]{var35, var36, var37, var38});
                     }
                  }
               }
            }

            return var12;
         } else {
            return List.of();
         }
      } else {
         return List.of();
      }
   }

   record Steering(double heading, int side) {
   }

   static final class Zone {
      final CrowdData.Emitter row;
      final String dimension;
      final List<double[]> contour;
      final double minX;
      final double maxX;
      final double minY;
      final double maxY;
      final double minZ;
      final double maxZ;

      Zone(CrowdData.Emitter var1, List<double[]> var2) {
         this.row = var1;
         this.dimension = var1.dim;
         this.contour = var2;
         double var3 = Double.POSITIVE_INFINITY;
         double var5 = Double.NEGATIVE_INFINITY;
         double var7 = Double.POSITIVE_INFINITY;
         double var9 = Double.NEGATIVE_INFINITY;
         double var11 = Double.POSITIVE_INFINITY;
         double var13 = Double.NEGATIVE_INFINITY;

         for (double[] var15 : var2) {
            var3 = Math.min(var3, var15[0]);
            var5 = Math.max(var5, var15[0]);
            var7 = Math.min(var7, var15[1]);
            var9 = Math.max(var9, var15[1]);
            var11 = Math.min(var11, var15[2]);
            var13 = Math.max(var13, var15[2]);
         }

         this.minX = var3;
         this.maxX = var5;
         this.minY = var7;
         this.maxY = var9;
         this.minZ = var11;
         this.maxZ = var13;
      }
   }
}
