package dev.bustling;

import java.util.ArrayList;
import java.util.List;

public final class CrowdSampler {
   private static final double TAU = Math.PI * 2;
   private static final double STRIDE = 1.25;
   private static final double TURN = 1.4;

   private CrowdSampler() {
   }

   public static void sample(CrowdData.Emitter var0, double var1, List<CrowdSampler.Ghost> var3) {
      sample(var0, var1, var3, null);
   }

   public static void sample(CrowdData.Emitter var0, double var1, List<CrowdSampler.Ghost> var3, double[] var4) {
      if (var0.enabled && var0.count > 0) {
         if (var0.isLine()) {
            samplePath(var0, var1, var3, var4);
         } else {
            sampleScatter(var0, var1, var3);
         }
      }
   }

   private static void sampleScatter(CrowdData.Emitter var0, double var1, List<CrowdSampler.Ghost> var3) {
      double var4 = Math.min(var0.a[1], var0.b[1]);
      long var6 = var0.id.hashCode();
      double var8 = Math.min(var0.a[0], var0.b[0]);
      double var10 = Math.max(var0.a[0], var0.b[0]);
      double var12 = Math.min(var0.a[2], var0.b[2]);
      double var14 = Math.max(var0.a[2], var0.b[2]);
      double var16 = (var8 + var10) * 0.5;
      double var18 = (var12 + var14) * 0.5;

      for (int var20 = 0; var20 < var0.count; var20++) {
         long var21 = mix(var6 * 31L + var20);
         double var23 = (Math.PI * 2) * unit(var21, 0L, 21);
         double var25 = Math.cos(var23);
         double var27 = Math.sin(var23);
         double var29 = var8 + 1.0 + Math.max(0.0, var10 - var8 - 2.0) * unit(var21, 0L, 31);
         double var31 = var12 + 1.0 + Math.max(0.0, var14 - var12 - 2.0) * unit(var21, 0L, 32);
         double var33 = Double.MAX_VALUE;
         if (Math.abs(var25) > 1.0E-4) {
            var33 = Math.min(var33, Math.abs(((var25 > 0.0 ? var10 : var8) - var29) / var25));
         }

         if (Math.abs(var27) > 1.0E-4) {
            var33 = Math.min(var33, Math.abs(((var27 > 0.0 ? var14 : var12) - var31) / var27));
         }

         if (!Double.isFinite(var33)) {
            var33 = Math.max(0.6, Math.min(var10 - var8, var14 - var12) * 0.5);
         }

         var33 = Math.max(0.6, var33 - 0.4);
         double var35 = 2.0 + 2.0 * unit(var21, 0L, 22);
         double var37 = 0.8 + 1.6 * unit(var21, 0L, 23);
         double var39 = var35 + var37;
         double var41 = (var1 + unit(var21, 0L, 24) * var39) / var39;
         long var43 = (long)Math.floor(var41);
         double var45 = var41 - var43;
         double var47 = Math.max(0.6, var0.speed * var35 * 0.55);
         double var49;
         if (var45 * var39 < var35) {
            double var51 = var45 * var39 / var35;
            var49 = var43 * var47 + var47 * (var51 * var51 * (3.0 - 2.0 * var51));
         } else {
            var49 = var43 * var47 + var47;
         }

         double var70 = var33 * 2.0;
         double var53 = (var49 % var70 + var70) % var70;
         boolean var55 = var53 <= var33;
         double var56 = var55 ? var53 : var70 - var53;
         double var58 = var29 + var25 * var56;
         double var60 = var31 + var27 * var56;
         float var62 = (float)Math.atan2(var55 ? var25 : -var25, var55 ? var27 : -var27);
         float var63 = (float)((Math.PI * 2) * var49 / 1.25 + (Math.PI * 2) * unit(var21, 0L, 7));
         double var64 = var45 * var39 < var35 ? Math.min(1.0, 4.0 * (var45 * var39 / var35) * (1.0 - var45 * var39 / var35)) : 0.0;
         float var66 = (float)var64;
         double var67 = (0.02 - 0.02 * Math.cos(2.0 * var63)) * var64;
         var3.add(new CrowdSampler.Ghost(var58, var4 + var67, var60, var62, (float)var0.alpha, (float)var0.size, var0.color, var20, var63, var66));
      }
   }

   private static void samplePath(CrowdData.Emitter var0, double var1, List<CrowdSampler.Ghost> var3, double[] var4) {
      List var5 = var0.path;
      if (var5 != null && var5.size() >= 2) {
         var5 = roundCorners(var5, 1.2, 48);
         int var6 = var5.size() - 1;
         double[] var7 = new double[var6];
         double var8 = 0.0;

         for (int var10 = 0; var10 < var6; var10++) {
            var7[var10] = dist((double[])var5.get(var10), (double[])var5.get(var10 + 1));
            var8 += var7[var10];
         }

         if (!(var8 < 1.0E-4)) {
            boolean var46 = dist((double[])var5.get(0), (double[])var5.get(var6)) < 0.75;
            long var11 = var0.id.hashCode();

            for (int var13 = 0; var13 < var0.count; var13++) {
               long var14 = mix(var11 * 31L + var13);
               double var16 = var4 != null && var13 < var4.length ? var1 - var4[var13] : var1;
               double var18 = var0.speed * (0.6 + unit(var14, 0L, 22) * 0.8);
               double var20;
               boolean var22;
               if (var46) {
                  boolean var23 = unit(var14, 0L, 23) < 0.5;
                  double var24 = mod(var16 * var18 + unit(var14, 0L, 21) * var8, var8);
                  var20 = var23 ? var8 - var24 : var24;
                  var22 = !var23;
               } else {
                  double var47 = var18 * (Math.PI / 2);
                  double var25 = 2.0 * var47 / var8;
                  double var27 = mod(var16 * var25 + (Math.PI * 2) * unit(var14, 0L, 21), Math.PI * 2);
                  var20 = 0.5 * var8 * (1.0 - Math.cos(var27));
                  var22 = Math.sin(var27) >= 0.0;
               }

               double[] var48 = pointAt(var5, var7, var8, var20);
               double[] var49 = pointAt(var5, var7, var8, var20 - 1.2);
               double[] var50 = pointAt(var5, var7, var8, var20 + 1.2);
               double var26 = var50[0] - var49[0];
               double var28 = var50[2] - var49[2];
               double var30 = Math.sqrt(var26 * var26 + var28 * var28);
               if (var30 < 1.0E-6) {
                  var26 = 0.0;
                  var28 = 1.0;
               } else {
                  var26 /= var30;
                  var28 /= var30;
               }

               double var32 = var22 ? 1.0 : -1.0;
               double var34 = Math.atan2(var26 * var32, var28 * var32);
               double var36 = var0.width > 0.0 ? var0.width / 2.0 : var0.spread;
               double var38 = (unit(var14, 0L, 23) - 0.5) * 2.0 * var36;
               double var40 = (unit(var14, 0L, 24) - 0.5) * 2.0 * var36;
               float var42 = (float)((Math.PI * 2) * var20 / 1.25 + (Math.PI * 2) * unit(var14, 0L, 25));
               double var43 = 0.02 - 0.02 * Math.cos(2.0 * var42);
               var3.add(
                  new CrowdSampler.Ghost(
                     var48[0] + var38, var48[1] + var43, var48[2] + var40, (float)var34, (float)var0.alpha, (float)var0.size, var0.color, var13, var42, 1.0F
                  )
               );
            }
         }
      }
   }

   private static double[] pointAt(List<double[]> var0, double[] var1, double var2, double var4) {
      if (var4 <= 0.0) {
         return (double[])var0.get(0);
      } else if (var4 >= var2) {
         return (double[])var0.get(var0.size() - 1);
      } else {
         double var6 = 0.0;

         for (int var8 = 0; var8 < var1.length; var8++) {
            if (var6 + var1[var8] >= var4) {
               double var9 = var1[var8] < 1.0E-9 ? 0.0 : (var4 - var6) / var1[var8];
               double[] var11 = (double[])var0.get(var8);
               double[] var12 = (double[])var0.get(var8 + 1);
               return new double[]{var11[0] + (var12[0] - var11[0]) * var9, var11[1] + (var12[1] - var11[1]) * var9, var11[2] + (var12[2] - var11[2]) * var9};
            }

            var6 += var1[var8];
         }

         return (double[])var0.get(var0.size() - 1);
      }
   }

   private static double dist(double[] var0, double[] var1) {
      double var2 = var1[0] - var0[0];
      double var4 = var1[1] - var0[1];
      double var6 = var1[2] - var0[2];
      return Math.sqrt(var2 * var2 + var4 * var4 + var6 * var6);
   }

   private static List<double[]> roundCorners(List<double[]> var0, double var1, int var3) {
      if (var0.size() < 3) {
         return var0;
      } else {
         ArrayList var4 = new ArrayList(var0.size() * var3);
         var4.add((double[])var0.get(0));

         for (int var5 = 1; var5 < var0.size() - 1; var5++) {
            double[] var6 = (double[])var0.get(var5 - 1);
            double[] var7 = (double[])var0.get(var5);
            double[] var8 = (double[])var0.get(var5 + 1);
            double var9 = dist(var7, var6);
            double var11 = dist(var7, var8);
            double var13 = Math.min(var1, Math.min(var9, var11) * 0.45);
            if (!(var13 < 0.05) && !(var9 < 1.0E-6) && !(var11 < 1.0E-6)) {
               double[] var15 = lerpTo(var7, var6, var13 / var9);
               double[] var16 = lerpTo(var7, var8, var13 / var11);
               var4.add(var15);

               for (int var17 = 1; var17 < var3; var17++) {
                  double var18 = (double)var17 / var3;
                  var4.add(quad(var15, var7, var16, var18));
               }

               var4.add(var16);
            } else {
               var4.add(var7);
            }
         }

         var4.add((double[])var0.get(var0.size() - 1));
         return var4;
      }
   }

   private static double[] lerpTo(double[] var0, double[] var1, double var2) {
      return new double[]{var0[0] + (var1[0] - var0[0]) * var2, var0[1] + (var1[1] - var0[1]) * var2, var0[2] + (var1[2] - var0[2]) * var2};
   }

   private static double[] quad(double[] var0, double[] var1, double[] var2, double var3) {
      double var5 = 1.0 - var3;
      double var7 = var5 * var5;
      double var9 = 2.0 * var5 * var3;
      double var11 = var3 * var3;
      return new double[]{
         var0[0] * var7 + var1[0] * var9 + var2[0] * var11,
         var0[1] * var7 + var1[1] * var9 + var2[1] * var11,
         var0[2] * var7 + var1[2] * var9 + var2[2] * var11
      };
   }

   private static double mod(double var0, double var2) {
      double var4 = var0 % var2;
      return var4 < 0.0 ? var4 + var2 : var4;
   }

   private static double smooth01(double var0) {
      if (var0 <= 0.0) {
         return 0.0;
      } else {
         return var0 >= 1.0 ? 1.0 : var0 * var0 * (3.0 - 2.0 * var0);
      }
   }

   private static long mix(long var0) {
      long var2 = var0 + -7046029254386353131L;
      var2 = (var2 ^ var2 >>> 30) * -4658895280553007687L;
      var2 = (var2 ^ var2 >>> 27) * -7723592293110705685L;
      return var2 ^ var2 >>> 31;
   }

   private static double unit(long var0, long var2, int var4) {
      long var5 = mix(var0 ^ var2 * -7046029254386353131L ^ var4 * -4417276706812531889L);
      return (var5 >>> 11) * 1.110223E-16F;
   }

   public record Ghost(double x, double y, double z, float yaw, float alpha, float size, int color, int idx, float gait, float move) {
   }
}
