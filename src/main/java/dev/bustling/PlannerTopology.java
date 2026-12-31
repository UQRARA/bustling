package dev.bustling;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

final class PlannerTopology {
   private PlannerTopology() {
   }

   static PlannerTopology.Chain arc(PlannerLayout var0, int var1, int var2, boolean var3) {
      ArrayList var4 = new ArrayList(var2);
      HashMap var5 = new HashMap();
      HashMap var6 = new HashMap();

      for (int var7 = 0; var7 < var2; var7++) {
         int var8 = Math.floorMod(var1 + (var3 ? -var7 : var7), var0.nodes.size());
         var4.add((double[])var0.nodes.get(var8).clone());
         Double var9 = var0.radii.get(var8);
         if (var9 != null) {
            var5.put(var7, var9);
         }

         String var10 = var0.junctions.get(var8);
         if (var10 != null) {
            var6.put(var7, var10);
         }
      }

      return new PlannerTopology.Chain(var4, var5, var6);
   }

   static PlannerTopology.Chain join(PlannerLayout var0, int var1, PlannerLayout var2, int var3) {
      PlannerTopology.Chain var4 = arc(var0, var1 == 0 ? var0.nodes.size() - 1 : 0, var0.nodes.size(), var1 == 0);
      PlannerTopology.Chain var5 = arc(var2, var3, var2.nodes.size(), var3 != 0);
      ArrayList var6 = new ArrayList<>(var4.points);
      HashMap var7 = new HashMap<>(var4.radii);
      HashMap var8 = new HashMap<>(var4.junctions);
      boolean var9 = same(Compat1201.last(var4.points), Compat1201.first(var5.points));
      int var10 = var9 ? 1 : 0;
      int var11 = var6.size() - var10;
      var6.addAll(var5.points.subList(var10, var5.points.size()));
      var5.radii.forEach((var2x, var3x) -> ((Map<Integer, Double>)var7).merge(var11 + var2x, var3x, Math::max));
      var5.junctions.forEach((var2x, var3x) -> var8.putIfAbsent(var11 + var2x, var3x));
      return new PlannerTopology.Chain(var6, var7, var8);
   }

   static boolean same(double[] var0, double[] var1) {
      return Math.hypot(var0[0] - var1[0], var0[2] - var1[2]) < 0.05 && Math.abs(var0[1] - var1[1]) < 0.05;
   }

   static boolean simpleChain(List<double[]> var0) {
      if (var0.size() < 2) {
         return false;
      } else {
         HashSet var1 = new HashSet();

         for (double[] var2 : var0) {
            if (!var1.add(List.of(var2[0], var2[2]))) {
               return false;
            }
         }

         for (int var4 = 0; var4 + 1 < var0.size(); var4++) {
            for (int var5 = var4 + 2; var5 + 1 < var0.size(); var5++) {
               if (intersects((double[])var0.get(var4), (double[])var0.get(var4 + 1), (double[])var0.get(var5), (double[])var0.get(var5 + 1))) {
                  return false;
               }
            }
         }

         return true;
      }
   }

   static boolean intersects(double[] var0, double[] var1, double[] var2, double[] var3) {
      double var4 = orientation(var0, var1, var2);
      double var6 = orientation(var0, var1, var3);
      double var8 = orientation(var2, var3, var0);
      double var10 = orientation(var2, var3, var1);
      if (var4 * var6 < 0.0 && var8 * var10 < 0.0) {
         return true;
      } else {
         double var12 = 1.0E-8;
         return Math.abs(var4) < var12 && onSegment(var2, var0, var1)
            || Math.abs(var6) < var12 && onSegment(var3, var0, var1)
            || Math.abs(var8) < var12 && onSegment(var0, var2, var3)
            || Math.abs(var10) < var12 && onSegment(var1, var2, var3);
      }
   }

   private static boolean onSegment(double[] var0, double[] var1, double[] var2) {
      return var0[0] >= Math.min(var1[0], var2[0])
         && var0[0] <= Math.max(var1[0], var2[0])
         && var0[2] >= Math.min(var1[2], var2[2])
         && var0[2] <= Math.max(var1[2], var2[2]);
   }

   private static double orientation(double[] var0, double[] var1, double[] var2) {
      return (var1[0] - var0[0]) * (var2[2] - var0[2]) - (var1[2] - var0[2]) * (var2[0] - var0[0]);
   }

   record Chain(List<double[]> points, Map<Integer, Double> radii, Map<Integer, String> junctions) {
      void apply(PlannerLayout var1, boolean var2) {
         var1.replace(this.points, this.radii, this.junctions, var2);
      }
   }
}
