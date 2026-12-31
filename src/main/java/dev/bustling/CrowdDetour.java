package dev.bustling;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.BooleanSupplier;
import java.util.function.ToDoubleFunction;

final class CrowdDetour {
   static final double PROBE_STEP = 0.5;
   private static final int RANGE = 11;
   private static final int MAX_VISITS = 64;
   private static final int[][] DIRECTIONS = new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

   private CrowdDetour() {
   }

   static List<CrowdDetour.Point> find(CrowdDetour.Point var0, double var1, double var3, CrowdDetour.Probe var5, BooleanSupplier var6) {
      if (var0 != null && Double.isFinite(var0.x) && Double.isFinite(var0.y) && Double.isFinite(var0.z) && Double.isFinite(var1) && Double.isFinite(var3)) {
         double var7 = var1 - var0.x;
         double var9 = var3 - var0.z;
         double var11 = Math.hypot(var7, var9);
         if (var11 < 0.5) {
            return List.of();
         } else {
            double var13 = Math.min(4.9, var11);
            double var15 = var0.x + var7 * var13 / var11;
            double var17 = var0.z + var9 * var13 / var11;
            return search(var0, var4 -> Math.hypot(var15 - var4.x, var17 - var4.z), 0.68, 0.72, var5, var6);
         }
      } else {
         return List.of();
      }
   }

   static List<CrowdDetour.Point> escape(CrowdDetour.Point var0, ToDoubleFunction<CrowdDetour.Point> var1, CrowdDetour.Probe var2, BooleanSupplier var3) {
      return search(var0, var1, 0.02, 0.0, var2, var3);
   }

   private static List<CrowdDetour.Point> search(
      CrowdDetour.Point var0, ToDoubleFunction<CrowdDetour.Point> var1, double var2, double var4, CrowdDetour.Probe var6, BooleanSupplier var7
   ) {
      double var8 = var1.applyAsDouble(var0);
      if (!Double.isFinite(var8)) {
         return List.of();
      } else {
         double var10 = Math.round(var0.x / 0.5) * 0.5;
         double var12 = Math.round(var0.z / 0.5) * 0.5;
         PriorityQueue var14 = new PriorityQueue<>(Comparator.comparingDouble(CrowdDetour.Node::priority).thenComparingDouble(CrowdDetour.Node::goal));
         HashMap var15 = new HashMap();
         CrowdDetour.Node var16 = new CrowdDetour.Node(new CrowdDetour.Cell(0, 0, Math.round(var0.y * 8.0)), var0, 0.0, var8, null);
         var14.add(var16);
         var15.put(var16.cell, 0.0);
         CrowdDetour.Node var17 = null;

         for (int var18 = 0; var18 < 64 && !var14.isEmpty() && var7.getAsBoolean(); var18++) {
            CrowdDetour.Node var19 = (CrowdDetour.Node)var14.remove();
            if (!(var19.length > ((Number)var15.getOrDefault(var19.cell, Double.POSITIVE_INFINITY)).doubleValue())) {
               double var20 = var8 - var19.goal - var19.length * 0.08;
               if (var19.previous != null && (var20 > var2 || var4 == 0.0 && var19.goal == 0.0)) {
                  var17 = var19;
                  var2 = var20;
                  if (var19.goal <= var4) {
                     break;
                  }
               }

               for (int[] var22 : DIRECTIONS) {
                  int var26 = var19.cell.x + var22[0];
                  int var27 = var19.cell.z + var22[1];
                  if (Math.abs(var26) <= 11
                     && Math.abs(var27) <= 11
                     && var7.getAsBoolean()
                     && (var19.previous == null || var19.previous.cell.x != var26 || var19.previous.cell.z != var27)) {
                     double var28 = var10 + var26 * 0.5;
                     double var30 = var12 + var27 * 0.5;
                     double var32 = var19.length + Math.hypot(var19.point.x - var28, var19.point.z - var30);
                     if (!(var32 > 13.0)) {
                        double var34 = var6.floor(var19.point, var28, var30);
                        if (Double.isFinite(var34)) {
                           CrowdDetour.Cell var36 = new CrowdDetour.Cell(var26, var27, Math.round(var34 * 8.0));
                           if (!(((Number)var15.getOrDefault(var36, Double.POSITIVE_INFINITY)).doubleValue() <= var32)) {
                              var15.put(var36, var32);
                              CrowdDetour.Point var37 = new CrowdDetour.Point(var28, var34, var30);
                              var14.add(new CrowdDetour.Node(var36, var37, var32, var1.applyAsDouble(var37), var19));
                           }
                        }
                     }
                  }
               }
            }
         }

         if (var17 == null) {
            return List.of();
         } else {
            ArrayList var38 = new ArrayList();

            for (CrowdDetour.Node var39 = var17; var39.previous != null; var39 = var39.previous) {
               var38.add(var39.point);
            }

            Collections.reverse(var38);
            return List.copyOf(var38);
         }
      }
   }

   private record Cell(int x, int z, long floor) {
   }

   private record Node(CrowdDetour.Cell cell, CrowdDetour.Point point, double length, double goal, CrowdDetour.Node previous) {
      double priority() {
         return this.length + this.goal * 1.17;
      }
   }

   record Point(double x, double y, double z) {
   }

   @FunctionalInterface
   interface Probe {
      double floor(CrowdDetour.Point var1, double var2, double var4);
   }
}
