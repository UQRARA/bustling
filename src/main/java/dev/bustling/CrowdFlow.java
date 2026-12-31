package dev.bustling;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

public final class CrowdFlow {
   private static final Map<CrowdData.Emitter, CrowdFlow.Shape> SHAPES = new WeakHashMap<>();

   private CrowdFlow() {
   }

   public static void clear() {
      SHAPES.clear();
   }

   private static long mix(long var0) {
      var0 = (var0 ^ var0 >>> 30) * -4658895280553007687L;
      var0 = (var0 ^ var0 >>> 27) * -7723592293110705685L;
      return var0 ^ var0 >>> 31;
   }

   private static double random(CrowdFlow.State var0) {
      var0.rng += -7046029254386353131L;
      return (mix(var0.rng) >>> 11) * 1.110223E-16F;
   }

   public static long signature(CrowdData.Emitter var0) {
      long var1 = 31L * var0.id.hashCode() + (var0.isLine() ? 1 : 0);
      var1 = 31L * var1 + Double.doubleToLongBits(var0.width);
      var1 = 31L * var1 + Double.doubleToLongBits(var0.size);
      if (DiffuserData.isDiffuser(var0)) {
         var1 = 31L * var1 + Double.doubleToLongBits(var0.diffuserRadius);
         var1 = 31L * var1 + Double.doubleToLongBits(var0.diffuserDecay);
      }

      for (double[] var3 : List.of(var0.a, var0.b)) {
         for (double var5 : var3) {
            var1 = 31L * var1 + Double.doubleToLongBits(var5);
         }
      }

      List<double[]> var14 = var0.isLine() ? NodeGeometry.path(var0) : NodeGeometry.polygon(var0);
      if (var14 != null) {
         for (double[] var15 : var14) {
            for (double var6 : var15) {
               var1 = 31L * var1 + Double.doubleToLongBits(var6);
            }
         }
      }

      return var1;
   }

   public static void prepare(CrowdData.Emitter var0) {
      CrowdFlow.Shape var1 = SHAPES.get(var0);
      if (var1 != null && var1.signature != signature(var0)) {
         SHAPES.remove(var0);
      }

      shape(var0);
   }

   private static CrowdFlow.Shape shape(CrowdData.Emitter var0) {
      long var1 = 0L;
      CrowdFlow.Shape var3 = SHAPES.get(var0);
      if (var3 != null) {
         return var3;
      } else {
         var1 = signature(var0);
         var3 = new CrowdFlow.Shape();
         var3.signature = var1;
         if (var0.isLine()) {
            int var4 = NodeGeometry.path(var0).size();
            var3.lengths = new double[var4];

            for (int var5 = 1; var5 < var4; var5++) {
               var3.lengths[var5] = var3.lengths[var5 - 1]
                  + Math.hypot(
                     NodeGeometry.path(var0).get(var5)[0] - NodeGeometry.path(var0).get(var5 - 1)[0],
                     NodeGeometry.path(var0).get(var5)[2] - NodeGeometry.path(var0).get(var5 - 1)[2]
                  );
            }

            var3.total = var4 == 0 ? 0.0 : var3.lengths[var4 - 1];
            var3.closed = var4 >= 4
               && Math.hypot(
                     NodeGeometry.path(var0).get(0)[0] - NodeGeometry.path(var0).get(var4 - 1)[0],
                     NodeGeometry.path(var0).get(0)[2] - NodeGeometry.path(var0).get(var4 - 1)[2]
                  )
                  < 0.05;
         } else if (CrowdBounds.polygon(var0)) {
            var3.triangles = CommonPolygonGeometry.triangulate(NodeGeometry.polygon(var0));
            var3.areas = new double[var3.triangles.size()];

            for (int var8 = 0; var8 < var3.areas.length; var8++) {
               int[] var9 = var3.triangles.get(var8);
               var3.total = var3.total
                  + CrowdBounds.area(
                     List.of(NodeGeometry.polygon(var0).get(var9[0]), NodeGeometry.polygon(var0).get(var9[1]), NodeGeometry.polygon(var0).get(var9[2]))
                  );
               var3.areas[var8] = var3.total;
            }
         }

         SHAPES.put(var0, var3);
         return var3;
      }
   }

   public static CrowdFlow.State create(CrowdData.Emitter var0, int var1) {
      CrowdFlow.State var2 = new CrowdFlow.State();
      var2.rng = mix(var0.id.hashCode() * 7919L + var1 * 104729L + 17L);
      CrowdFlow.Shape var3 = shape(var0);
      if (var0.isLine()) {
         var2.progress = random(var2) * var3.total;
         var2.direction = random(var2) < 0.5 ? -1 : 1;
         double var10001 = (0.15 + 0.45 * random(var2)) * Math.max(0.0, var0.width * 0.5 - Math.max(0.18, Math.min(1.2, 0.3 * var0.size / 1.875)) - 0.04);
         var2.lane = NodeGeometry.initialLane(var0, var1);
         double[] var4 = at(var0, var2, var2.progress + var2.direction * 0.2);
         double[] var5 = at(var0, var2, var2.progress);
         var2.heading = Math.atan2(var4[0] - var5[0], var4[2] - var5[2]);
      } else {
         var2.heading = random(var2) * Math.PI * 2.0;
      }

      return var2;
   }

   private static double wrap(double var0, double var2) {
      return var2 <= 0.0 ? 0.0 : (var0 % var2 + var2) % var2;
   }

   static double[] at(CrowdData.Emitter var0, CrowdFlow.State var1, double var2) {
      CrowdFlow.Shape var4 = shape(var0);
      if (NodeGeometry.path(var0) != null && NodeGeometry.path(var0).size() >= 2) {
         double var5 = var4.closed ? wrap(var2, var4.total) : Math.max(0.0, Math.min(var4.total, var2));
         int var7 = Arrays.binarySearch(var4.lengths, var5);
         if (var7 < 0) {
            var7 = -var7 - 1;
         }

         var7 = Math.max(1, Math.min(NodeGeometry.path(var0).size() - 1, var7));
         double[] var8 = NodeGeometry.path(var0).get(var7 - 1);
         double[] var9 = NodeGeometry.path(var0).get(var7);
         double var10 = var4.lengths[var7] - var4.lengths[var7 - 1];
         double var12 = var10 < 1.0E-9 ? 0.0 : (var5 - var4.lengths[var7 - 1]) / var10;
         double var14 = var9[0] - var8[0];
         double var16 = var9[2] - var8[2];
         double var18 = Math.hypot(var14, var16);
         double var10001 = var1.direction;
         double var20 = NodeGeometry.lane(var1.lane, var0, var2);
         double var22 = var8[0] + (var9[0] - var8[0]) * var12;
         double var24 = var8[2] + (var9[2] - var8[2]) * var12;
         if (var18 > 1.0E-8) {
            var22 -= var16 / var18 * var20;
            var24 += var14 / var18 * var20;
         }

         if (!CrowdBounds.inside(var0, var22, var24, Math.max(0.18, Math.min(1.2, 0.3 * var0.size / 1.875)))) {
            var22 = var8[0] + (var9[0] - var8[0]) * var12;
            var24 = var8[2] + (var9[2] - var8[2]) * var12;
         }

         return new double[]{var22, var8[1] + (var9[1] - var8[1]) * var12, var24};
      } else {
         return new double[]{var0.a[0], var0.a[1], var0.a[2]};
      }
   }

   private static double[] interior(CrowdData.Emitter var0, CrowdFlow.State var1, double var2) {
      double var4 = var2 + 0.04;
      if (DiffuserData.isDiffuser(var0)) {
         double var25 = random(var1) * Math.PI * 2.0;
         double var26 = Math.max(0.0, var0.diffuserRadius - var4) * DiffuserData.sampleRadius(random(var1), var0.diffuserDecay);
         return new double[]{var0.a[0] + Math.cos(var25) * var26, var0.a[1], var0.a[2] + Math.sin(var25) * var26};
      } else {
         CrowdFlow.Shape var6 = shape(var0);

         for (int var7 = 0; var7 < 64; var7++) {
            double var12 = Math.min(var0.a[1], var0.b[1]);
            double var8;
            double var10;
            if (CrowdBounds.polygon(var0) && var6.total > 0.0 && !var6.triangles.isEmpty()) {
               double var14 = random(var1) * var6.total;
               int var16 = Arrays.binarySearch(var6.areas, var14);
               if (var16 < 0) {
                  var16 = -var16 - 1;
               }

               var16 = Math.min(var16, var6.triangles.size() - 1);
               int[] var17 = var6.triangles.get(var16);
               double[] var18 = NodeGeometry.polygon(var0).get(var17[0]);
               double[] var19 = NodeGeometry.polygon(var0).get(var17[1]);
               double[] var20 = NodeGeometry.polygon(var0).get(var17[2]);
               double var21 = Math.sqrt(random(var1));
               double var23 = random(var1);
               var8 = (1.0 - var21) * var18[0] + var21 * (1.0 - var23) * var19[0] + var21 * var23 * var20[0];
               var10 = (1.0 - var21) * var18[2] + var21 * (1.0 - var23) * var19[2] + var21 * var23 * var20[2];
               var12 = var18[1];
            } else {
               var8 = Math.min(var0.a[0], var0.b[0]) + var4 + random(var1) * Math.max(0.0, Math.abs(var0.b[0] - var0.a[0]) - 2.0 * var4);
               var10 = Math.min(var0.a[2], var0.b[2]) + var4 + random(var1) * Math.max(0.0, Math.abs(var0.b[2] - var0.a[2]) - 2.0 * var4);
            }

            if (CrowdBounds.inside(var0, var8, var10, var2)) {
               return new double[]{var8, var12, var10};
            }
         }

         return null;
      }
   }

   public static double[] spawn(CrowdData.Emitter var0, int var1, double var2) {
      CrowdFlow.State var4 = create(var0, var1);
      return var0.isLine() ? at(var0, var4, var4.progress) : interior(var0, var4, var2);
   }

   public static void attach(CrowdData.Emitter var0, CrowdFlow.State var1, double var2, double var4) {
      if (var0.isLine()) {
         locate(var0, var1, var2, var4, Double.POSITIVE_INFINITY);
      }
   }

   private static void locate(CrowdData.Emitter var0, CrowdFlow.State var1, double var2, double var4, double var6) {
      CrowdFlow.Shape var8 = shape(var0);
      double var9 = Double.POSITIVE_INFINITY;
      double var11 = var1.progress;

      for (int var13 = 1; var13 < NodeGeometry.path(var0).size(); var13++) {
         double[] var14 = NodeGeometry.path(var0).get(var13 - 1);
         double[] var15 = NodeGeometry.path(var0).get(var13);
         double var16 = var15[0] - var14[0];
         double var18 = var15[2] - var14[2];
         double var20 = var16 * var16 + var18 * var18;
         double var22 = var20 < 1.0E-12 ? 0.0 : Math.max(0.0, Math.min(1.0, ((var2 - var14[0]) * var16 + (var4 - var14[2]) * var18) / var20));
         double var24 = var8.lengths[var13 - 1] + Math.sqrt(var20) * var22;
         double var26 = var24 - var1.progress;
         if (var8.closed && var8.total > 0.0) {
            var26 -= Math.round(var26 / var8.total) * var8.total;
         }

         if (!(Math.abs(var26) > var6)) {
            double var28 = Math.hypot(var2 - var14[0] - var16 * var22, var4 - var14[2] - var18 * var22) + Math.abs(var26) * 0.002;
            if (var28 < var9) {
               var9 = var28;
               var11 = var1.progress + var26;
            }
         }
      }

      var1.progress = var8.closed ? wrap(var11, var8.total) : Math.max(0.0, Math.min(var8.total, var11));
   }

   public static double[] velocity(CrowdData.Emitter var0, CrowdFlow.State var1, double var2, double var4, double var6) {
      double var8;
      double var10;
      if (var0.isLine()) {
         CrowdFlow.Shape var12 = shape(var0);
         if (var12.total < 0.05) {
            return new double[]{0.0, 0.0};
         }

         if (!var12.closed) {
            if (var1.progress >= var12.total - 0.06 && var1.direction > 0) {
               var1.direction = -1;
            } else if (var1.progress <= 0.06 && var1.direction < 0) {
               var1.direction = 1;
            }
         }

         double[] var13 = at(var0, var1, var1.progress + var1.direction * Math.max(0.4, Math.min(0.9, var0.speed * 0.6)));
         var8 = var13[0];
         var10 = var13[2];
      } else {
         if (!var1.target || Math.hypot(var1.targetX - var2, var1.targetZ - var4) < 0.3 || var1.stuck > 20) {
            var1.target = false;
            var1.stuck = 0;

            for (int var21 = 0; var21 < 32 && !DiffuserData.isDiffuser(var0); var21++) {
               double var24 = random(var1) * Math.PI * 2.0;
               double var15 = 1.5 + random(var1) * 4.0;
               double var17 = var2 + Math.sin(var24) * var15;
               double var19 = var4 + Math.cos(var24) * var15;
               if (CrowdBounds.segment(var0, var2, var4, var17, var19, var6)) {
                  var1.targetX = var17;
                  var1.targetZ = var19;
                  var1.target = true;
                  break;
               }
            }

            if (!var1.target) {
               double[] var22 = interior(var0, var1, var6);
               if (var22 != null && CrowdBounds.segment(var0, var2, var4, var22[0], var22[2], var6)) {
                  var1.targetX = var22[0];
                  var1.targetZ = var22[2];
                  var1.target = true;
               }
            }
         }

         if (!var1.target) {
            return new double[]{0.0, 0.0};
         }

         var8 = var1.targetX;
         var10 = var1.targetZ;
      }

      double var23 = var8 - var2;
      double var14 = var10 - var4;
      double var16 = Math.hypot(var23, var14);
      double var18 = Math.max(0.0, Math.min(5.0, var0.speed));
      return var16 < 0.03 ? new double[]{0.0, 0.0} : new double[]{var23 / var16 * var18, var14 / var16 * var18};
   }

   public static void moved(CrowdData.Emitter var0, CrowdFlow.State var1, double var2, double var4, double var6) {
      if (var6 < 0.002) {
         var1.stuck++;
      } else {
         var1.stuck = 0;
         if (var0.isLine()) {
            locate(var0, var1, var2, var4, Math.max(0.8, var6 * 3.0));
         }
      }
   }

   public static double rotate(double var0, double var2, double var4) {
      double var6 = Math.atan2(Math.sin(var2 - var0), Math.cos(var2 - var0));
      return var0 + Math.max(-var4, Math.min(var4, var6));
   }

   private static final class Shape {
      long signature;
      double[] lengths;
      double total;
      boolean closed;
      List<int[]> triangles;
      double[] areas;
   }

   public static final class State {
      public double progress;
      public double lane;
      public double heading;
      public double targetX;
      public double targetZ;
      public int direction = 1;
      public int stuck;
      private long rng;
      private boolean target;
      public PathBranches.Route branchRoute;
   }
}
