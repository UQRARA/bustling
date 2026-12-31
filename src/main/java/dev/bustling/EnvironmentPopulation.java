package dev.bustling;

import java.util.Locale;

final class EnvironmentPopulation {
   private static final double RETENTION_PER_TICK = 0.92;
   private double first = 1.0;
   private double ratio = 1.0;

   static double daylight(long var0) {
      return daylight(var0, 0.7, 1.0, 0.7, 0.4);
   }

   static double daylight(long var0, double var2, double var4, double var6, double var8) {
      long var10 = Math.floorMod(var0, 24000);
      if (var10 < 2000L) {
         return transition(var8, var2, var4, (var10 + 2000L) / 4000.0);
      } else if (var10 < 12000L) {
         return var4;
      } else if (var10 < 16000L) {
         return transition(var4, var6, var8, (var10 - 12000L) / 4000.0);
      } else {
         return var10 < 22000L ? var8 : transition(var8, var2, var4, (var10 - 22000L) / 4000.0);
      }
   }

   private static double transition(double var0, double var2, double var4, double var6) {
      double var8 = ease(var6);
      return var8 < 0.5 ? var0 + (var2 - var0) * var8 * 2.0 : var2 + (var4 - var2) * (var8 * 2.0 - 1.0);
   }

   static double precipitation(double var0, double var2) {
      return precipitation(var0, 1.0, var2);
   }

   static double precipitation(double var0, double var2, double var4) {
      return var2 + (var4 - var2) * ease(var0);
   }

   private static double ease(double var0) {
      double var2 = Compat1201.clamp(var0, 0.0, 1.0);
      return var2 * var2 * (3.0 - 2.0 * var2);
   }

   void reset(double var1) {
      this.first = this.ratio = var1;
   }

   void advance(double var1, long var3) {
      double var5 = Math.pow(0.92, var3);
      double var7 = this.first - var1;
      this.first = var1 + var5 * var7;
      this.ratio = var1 + var5 * (this.ratio - var1 + var3 * 0.07999999999999996 * var7);
      if (Math.abs(this.ratio - var1) < 1.0E-4 && Math.abs(this.first - var1) < 1.0E-4) {
         this.reset(var1);
      }
   }

   double ratio() {
      return this.ratio;
   }

   static enum Condition {
      DAWN(70),
      DAY(100),
      DUSK(70),
      NIGHT(40),
      CLEAR(100),
      RAIN(70),
      SNOW(50);

      final int defaultPercent;

      private Condition(int var3) {
         this.defaultPercent = var3;
      }

      String key() {
         return this.name().toLowerCase(Locale.ROOT);
      }
   }
}
