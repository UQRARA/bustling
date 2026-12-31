package dev.bustling;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.RandomAccess;
import java.util.WeakHashMap;
import java.util.Map.Entry;

final class NodeGeometry {
   static final double MIN_RADIUS = 0.25;
   static final double MAX_RADIUS = 64.0;
   private static final ThreadLocal<Map<CrowdData.Emitter, NodeGeometry.Cached>> CACHE = ThreadLocal.withInitial(WeakHashMap::new);

   static boolean sample(List<double[]> var0, double[] var1) {
      return var0 instanceof NodeGeometry.Contour var2 && var2.samples.containsKey(var1);
   }

   static int controlEdge(List<double[]> var0, int var1) {
      return var0 instanceof NodeGeometry.Contour var2 ? var2.edges[var1] : var1;
   }

   private NodeGeometry() {
   }

   static List<double[]> path(CrowdData.Emitter var0) {
      return rounded(var0) && var0.isLine() ? effective(var0, var0.path) : var0.path;
   }

   static List<double[]> polygon(CrowdData.Emitter var0) {
      return rounded(var0) && !var0.isLine() ? effective(var0, var0.polygon) : var0.polygon;
   }

   private static boolean rounded(CrowdData.Emitter var0) {
      return var0.nodeRadii != null && !var0.nodeRadii.isEmpty();
   }

   private static List<double[]> effective(CrowdData.Emitter var0, List<double[]> var1) {
      Map var2 = CACHE.get();
      NodeGeometry.Cached var3 = (NodeGeometry.Cached)var2.get(var0);
      if (var3 != null && var3.source == var1 && var3.radii == var0.nodeRadii) {
         return var3.contour;
      } else {
         List var4 = build(var0, var0.nodeRadii);
         var2.put(var0, new NodeGeometry.Cached(var1, var0.nodeRadii, var4));
         return var4;
      }
   }

   static List<double[]> controls(CrowdData.Emitter var0) {
      if (DiffuserData.isDiffuser(var0)) {
         return List.of();
      } else if (var0.isLine()) {
         if (var0.path == null) {
            return List.of();
         } else {
            return ring(var0.path) ? var0.path.subList(0, var0.path.size() - 1) : var0.path;
         }
      } else if (var0.polygon != null && var0.polygon.size() >= (openBoundary(var0) ? 2 : 3)) {
         return var0.polygon;
      } else {
         double var1 = Math.min(var0.a[0], var0.b[0]);
         double var3 = Math.max(var0.a[0], var0.b[0]);
         double var5 = Math.min(var0.a[2], var0.b[2]);
         double var7 = Math.max(var0.a[2], var0.b[2]);
         double var9 = Math.min(var0.a[1], var0.b[1]);
         return List.of(new double[]{var1, var9, var5}, new double[]{var3, var9, var5}, new double[]{var3, var9, var7}, new double[]{var1, var9, var7});
      }
   }

   static double requested(CrowdData.Emitter var0, int var1) {
      return rounded(var0) ? storedRadius(var0.nodeRadii, var1) : 0.0;
   }

   private static double storedRadius(Map<Integer, Double> var0, int var1) {
      Double var2 = (Double)var0.get(var1);
      return var2 != null && Double.isFinite(var2) && var2 >= 0.25 && var2 <= 64.0 ? var2 : 0.0;
   }

   static double maxRadius(CrowdData.Emitter var0, List<double[]> var1, int var2) {
      if (var0.pathJunctions != null && var0.pathJunctions.containsKey(var2)) {
         return 0.0;
      } else {
         NodeGeometry.Corner var3 = corner(var1, var2, closed(var0));
         return var3 == null ? 0.0 : var3.radius(64.0);
      }
   }

   static boolean set(CrowdData.Emitter var0, int var1, double var2) {
      if (var2 == requested(var0, var1)) {
         return false;
      } else {
         var0.nodeRadii = changed(var0, var1, var2);
         return true;
      }
   }

   private static Map<Integer, Double> changed(CrowdData.Emitter var0, int var1, double var2) {
      HashMap var4 = new HashMap();
      if (rounded(var0)) {
         var4.putAll(var0.nodeRadii);
      }

      if (var2 > 0.0) {
         var4.put(var1, var2);
      } else {
         var4.remove(var1);
      }

      return var4.isEmpty() ? null : Map.copyOf(var4);
   }

   static boolean valid(CrowdData.Emitter var0) {
      if (!rounded(var0)) {
         return true;
      } else {
         List var1 = controls(var0);
         if (var0.nodeRadii.size() > var1.size()) {
            return false;
         } else {
            for (Entry var3 : var0.nodeRadii.entrySet()) {
               Integer var4 = (Integer)var3.getKey();
               Double var5 = (Double)var3.getValue();
               if (var4 == null || var5 == null || !Double.isFinite(var5) || var5 < 0.25 || var5 > 64.0 || maxRadius(var0, var1, var4) <= 0.0) {
                  return false;
               }
            }

            return true;
         }
      }
   }

   static List<double[]> preview(CrowdData.Emitter var0, int var1, double var2) {
      return build(var0, changed(var0, var1, var2));
   }

   static double bodyRadius(CrowdData.Emitter var0) {
      return Compat1201.clamp(0.3 * var0.size / 1.875, 0.18, 1.2);
   }

   static double laneRoom(CrowdData.Emitter var0, double var1) {
      return Math.max(0.0, var0.width * 0.5 - var1 - 0.055);
   }

   static double initialLane(CrowdData.Emitter var0, int var1) {
      double var2 = Integer.toUnsignedLong(var0.id.hashCode()) * 2.3283064E-10F + var1 * 0.6180339887498949;
      return (2.0 * (var2 - Math.floor(var2)) - 1.0) * 0.92 * laneRoom(var0, bodyRadius(var0));
   }

   static double pathLength(CrowdData.Emitter var0) {
      List var1 = path(var0);
      if (var1 != null && var1.size() >= 2) {
         double var2 = 0.0;
         double[] var4 = (double[])Compat1201.first(var1);

         for (int var5 = 1; var5 < var1.size(); var5++) {
            double[] var6 = (double[])var1.get(var5);
            var2 += Math.hypot(var6[0] - var4[0], var6[2] - var4[2]);
            var4 = var6;
         }

         return var2;
      } else {
         return 0.0;
      }
   }

   static double lane(double var0, CrowdData.Emitter var2, double var3) {
      if (var0 != 0.0 && rounded(var2) && path(var2) instanceof NodeGeometry.Contour var5 && !var5.bends.isEmpty()) {
         double var18 = var5.normalize(var3);
         double var8 = Math.abs(var0);
         double var10 = var8;

         for (NodeGeometry.BendSpan var13 : var5.bends) {
            if (!(var0 * var13.turnSign <= 0.0) && !(var8 <= var13.radius * 0.55)) {
               double var14 = Compat1201.clamp(var8 * 2.5, 1.5, 8.0);
               double var16 = var13.radius * 0.55 + (var8 - var13.radius * 0.55) * ease(var5.distance(var13, var18) / var14);
               var10 = Math.min(var10, var16);
            }
         }

         return Math.copySign(var10, var0);
      } else {
         return var0;
      }
   }

   static double bendSpeed(CrowdData.Emitter var0, double var1, double var3) {
      if (rounded(var0) && path(var0) instanceof NodeGeometry.Contour var5 && !var5.bends.isEmpty()) {
         double var18 = var5.normalize(var1);
         double var8 = Compat1201.clamp(var3 * 0.65, 1.0, 3.5);
         double var10 = var3;

         for (NodeGeometry.BendSpan var13 : var5.bends) {
            double var14 = Math.max(0.55, var13.radius * 2.4);
            if (!(var14 >= var3)) {
               double var16 = var14 + (var3 - var14) * ease(var5.distance(var13, var18) / var8);
               var10 = Math.min(var10, var16);
            }
         }

         return var10;
      } else {
         return var3;
      }
   }

   private static double ease(double var0) {
      double var2 = Compat1201.clamp(var0, 0.0, 1.0);
      return var2 * var2 * (3.0 - 2.0 * var2);
   }

   private static List<double[]> build(CrowdData.Emitter var0, Map<Integer, Double> var1) {
      List var2 = controls(var0);
      boolean var3 = var0.isLine();
      boolean var4 = closed(var0);
      ArrayList var5 = new ArrayList();
      ArrayList var6 = new ArrayList(var2.size() + (var1 == null ? 0 : var1.size() * 8));
      IdentityHashMap var7 = new IdentityHashMap();
      ArrayList var8 = new ArrayList();
      int var9 = var2.size();
      NodeGeometry.Corner[] var10 = new NodeGeometry.Corner[var9];
      double[] var11 = new double[var9];
      double[] var12 = new double[var9];
      Arrays.fill(var12, 1.0);

      for (int var13 = 0; var13 < var9; var13++) {
         double var14 = var1 == null ? 0.0 : storedRadius(var1, var13);
         if (var14 != 0.0 && (var0.pathJunctions == null || !var0.pathJunctions.containsKey(var13))) {
            NodeGeometry.Corner var16 = corner(var2, var13, var4);
            if (var16 != null) {
               var10[var13] = var16;
               var11[var13] = var16.radius(var14);
            }
         }
      }

      for (int var23 = 0; var23 < var9 - (var4 ? 0 : 1); var23++) {
         int var25 = (var23 + 1) % var9;
         if (var10[var23] != null && var10[var25] != null) {
            double[] var15 = (double[])var2.get(var23);
            double[] var28 = (double[])var2.get(var25);
            double var17 = Math.hypot(var15[0] - var28[0], var15[2] - var28[2]) * 0.94;
            double var19 = var11[var23] * var10[var23].trimPerRadius + var11[var25] * var10[var25].trimPerRadius;
            double var21 = Math.min(1.0, var17 / var19);
            var12[var23] = Math.min(var12[var23], var21);
            var12[var25] = Math.min(var12[var25], var21);
         }
      }

      for (int var24 = 0; var24 < var9; var24++) {
         NodeGeometry.Corner var26 = var10[var24];
         if (var26 == null) {
            var6.add((double[])var2.get(var24));
            var8.add(var24);
         } else {
            int var27 = var6.size();
            double var29 = var11[var24] * var12[var24];
            var26.append(var6, var29);
            if (var3) {
               var5.add(new NodeGeometry.Bend(var27, var6.size() - 1, var29, Math.signum(var26.turn)));
            }

            int var18 = var6.size() - 1;

            for (int var30 = var27; var30 <= var18; var30++) {
               var7.put((double[])var6.get(var30), Boolean.TRUE);
               var8.add((var30 - var27) * 2 + 1 < var18 - var27 ? Math.floorMod(var24 - 1, var9) : var24);
            }
         }
      }

      if (var4 && var3 && !var6.isEmpty()) {
         var6.add((double[])Compat1201.first(var6));
      }

      return new NodeGeometry.Contour(var6, var7, var5, var8, var4 && var3);
   }

   private static boolean ring(List<double[]> var0) {
      if (var0 != null && var0.size() >= 4) {
         double[] var1 = (double[])Compat1201.first(var0);
         double[] var2 = (double[])Compat1201.last(var0);
         return Math.hypot(var1[0] - var2[0], var1[2] - var2[2]) < 0.05;
      } else {
         return false;
      }
   }

   static boolean activeLayout(CrowdData.Emitter var0) {
      return var0.enabled && !openBoundary(var0) && !inverted(var0) && !JurisdictionZones.isJurisdiction(var0);
   }

   static boolean openBoundary(CrowdData.Emitter var0) {
      return var0 != null && Boolean.TRUE.equals(var0.openBoundary);
   }

   static boolean inverted(CrowdData.Emitter var0) {
      return var0 != null && Boolean.TRUE.equals(var0.inverted);
   }

   static boolean closed(CrowdData.Emitter var0) {
      return var0.isLine() ? ring(var0.path) : !openBoundary(var0);
   }

   private static NodeGeometry.Corner corner(List<double[]> var0, int var1, boolean var2) {
      int var3 = var0.size();
      if (var3 >= 3 && var1 >= 0 && var1 < var3 && (var2 || var1 != 0 && var1 != var3 - 1)) {
         int var4 = (var1 + var3 - 1) % var3;
         int var5 = (var1 + 1) % var3;
         double[] var6 = (double[])var0.get(var4);
         double[] var7 = (double[])var0.get(var1);
         double[] var8 = (double[])var0.get(var5);
         double var9 = var7[0] - var6[0];
         double var11 = var7[2] - var6[2];
         double var13 = var8[0] - var7[0];
         double var15 = var8[2] - var7[2];
         double var17 = Math.hypot(var9, var11);
         double var19 = Math.hypot(var13, var15);
         if (!(var17 < 0.05) && !(var19 < 0.05)) {
            var9 /= var17;
            var11 /= var17;
            var13 /= var19;
            var15 /= var19;
            double var21 = Math.atan2(var9 * var15 - var11 * var13, var9 * var13 + var11 * var15);
            double var23 = Math.abs(var21);
            if (!(var23 < 0.01) && !(var23 > 3.1315926535897933)) {
               double var25 = Math.min(var17, var19);
               double var27 = var25 * 0.94;
               if (var2) {
                  for (int var29 = 0; var29 < var3; var29++) {
                     if (var29 != var4 && var29 != var1) {
                        double var30 = distance(var7, (double[])var0.get(var29), (double[])var0.get((var29 + 1) % var3));
                        if (var30 < var25 * 0.98) {
                           var27 = Math.min(var27, var30 * 0.45);
                        }
                     }
                  }
               }

               return var27 < 0.02
                  ? null
                  : new NodeGeometry.Corner(
                     var7, var9, var11, var13, var15, (var7[1] - var6[1]) / var17, (var8[1] - var7[1]) / var19, var21, Math.tan(var23 * 0.5), var27
                  );
            } else {
               return null;
            }
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   private static double distance(double[] var0, double[] var1, double[] var2) {
      double var3 = var2[0] - var1[0];
      double var5 = var2[2] - var1[2];
      double var7 = var3 * var3 + var5 * var5;
      double var9 = var7 == 0.0 ? 0.0 : Compat1201.clamp(((var0[0] - var1[0]) * var3 + (var0[2] - var1[2]) * var5) / var7, 0.0, 1.0);
      return Math.hypot(var0[0] - var1[0] - var3 * var9, var0[2] - var1[2] - var5 * var9);
   }

   private record Bend(int first, int last, double radius, double turnSign) {
   }

   private record BendSpan(double start, double end, double radius, double turnSign) {
   }

   private record Cached(List<double[]> source, Map<Integer, Double> radii, List<double[]> contour) {
   }

   private static final class Contour extends AbstractList<double[]> implements RandomAccess {
      private final List<double[]> points;
      private final IdentityHashMap<double[], Boolean> samples;
      private final List<NodeGeometry.BendSpan> bends;
      private final int[] edges;
      private final boolean ring;
      private final double total;

      Contour(List<double[]> var1, IdentityHashMap<double[], Boolean> var2, List<NodeGeometry.Bend> var3, List<Integer> var4, boolean var5) {
         this.points = List.copyOf(var1);
         this.samples = var2;
         this.edges = var4.stream().mapToInt(Integer::intValue).toArray();
         this.ring = var5;
         if (var3.isEmpty()) {
            this.bends = List.of();
            this.total = 0.0;
         } else {
            double[] var6 = new double[var1.size()];

            for (int var7 = 1; var7 < var6.length; var7++) {
               double[] var8 = (double[])var1.get(var7 - 1);
               double[] var9 = (double[])var1.get(var7);
               var6[var7] = var6[var7 - 1] + Math.hypot(var9[0] - var8[0], var9[2] - var8[2]);
            }

            this.total = var6[var6.length - 1];
            this.bends = var3.stream().map(var1x -> new NodeGeometry.BendSpan(var6[var1x.first], var6[var1x.last], var1x.radius, var1x.turnSign)).toList();
         }
      }

      double normalize(double var1) {
         return this.ring ? (var1 % this.total + this.total) % this.total : Compat1201.clamp(var1, 0.0, this.total);
      }

      double distance(NodeGeometry.BendSpan var1, double var2) {
         if (var2 < var1.start) {
            double var6 = var1.start - var2;
            return this.ring ? Math.min(var6, this.total - var1.end + var2) : var6;
         } else if (var2 > var1.end) {
            double var4 = var2 - var1.end;
            return this.ring ? Math.min(var4, this.total - var2 + var1.start) : var4;
         } else {
            return 0.0;
         }
      }

      public double[] get(int var1) {
         return this.points.get(var1);
      }

      @Override
      public int size() {
         return this.points.size();
      }
   }

   private record Corner(double[] point, double ux, double uz, double vx, double vz, double dyIn, double dyOut, double turn, double trimPerRadius, double limit) {
      double radius(double var1) {
         return Math.min(var1, this.limit / this.trimPerRadius);
      }

      void append(List<double[]> var1, double var2) {
         double var4 = var2 * this.trimPerRadius;
         double var6 = this.point[0] - this.ux * var4;
         double var8 = this.point[2] - this.uz * var4;
         double var10 = this.point[1] - this.dyIn * var4;
         double var12 = this.point[1] + this.dyOut * var4;
         double var14 = Math.signum(this.turn);
         double var16 = var6 - this.uz * var2 * var14;
         double var18 = var8 + this.ux * var2 * var14;
         double var20 = var6 - var16;
         double var22 = var8 - var18;
         int var24 = Compat1201.clamp((long)((int)Math.ceil(Math.abs(this.turn) * Math.max(5.092958178940651, var2 / 1.6))), 2, 64);
         var1.add(new double[]{var6, var10, var8});

         for (int var25 = 1; var25 < var24; var25++) {
            double var26 = (double)var25 / var24;
            double var28 = this.turn * var26;
            double var30 = Math.sin(var28);
            double var32 = Math.cos(var28);
            var1.add(new double[]{var16 + var20 * var32 - var22 * var30, var10 + (var12 - var10) * var26, var18 + var20 * var30 + var22 * var32});
         }

         var1.add(new double[]{this.point[0] + this.vx * var4, var12, this.point[2] + this.vz * var4});
      }
   }
}
