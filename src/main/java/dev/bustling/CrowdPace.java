package dev.bustling;

final class CrowdPace {
   private CrowdPace() {
   }

   static CrowdPace.Style style(int var0) {
      return switch (Math.floorMod(var0, 8)) {
         case 1 -> CrowdPace.Style.RUN;
         case 2, 5 -> CrowdPace.Style.BACKPEDAL;
         default -> CrowdPace.Style.WALK;
      };
   }

   static boolean facesPlayer(CrowdPace.Style var0, boolean var1, boolean var2) {
      return var1 || var0 == CrowdPace.Style.BACKPEDAL && !var2;
   }

   static double repulsionSpeed(double var0, double var2, int var4) {
      if (var4 <= 0) {
         return 0.0;
      } else {
         double var5 = Compat1201.clamp(1.0 - var2 / var4, 0.0, 1.0);
         return Math.max(0.2, var0) * 2.5 * Math.pow(var5, 1.2);
      }
   }

   static double runningEffort(boolean var0, double var1, int var3) {
      double var4 = var0 ? (var1 - 2.0 - 0.3) / 1.3 : (var3 - var1) / Math.max(0.5, var3 * 0.65);
      double var6 = Compat1201.clamp(var4, 0.0, 1.0);
      return var6 * var6 * (3.0 - 2.0 * var6);
   }

   static double speed(double var0, double var2, double var4) {
      double var6 = Compat1201.clamp(var2 * 1.9, 3.8, 7.0);
      return var0 + Math.max(0.0, var6 - var0) * var4;
   }

   static boolean movesOutward(double var0, double var2, double var4, double var6) {
      return var0 * var4 + var2 * var6 >= -1.0E-8;
   }

   static boolean holdsRetreat(double var0, int var2) {
      return var0 <= var2 + 1;
   }

   static double pursuit(double var0, double var2, double var4) {
      return Math.abs(var2) > 8.0 * var4 ? 0.0 : Compat1201.clamp(var0 + var2 - 0.5 * var4, 0.0, 0.7);
   }

   static boolean escapeRunning(boolean var0, double var1, double var3, int var5, double var6) {
      return var0 ? var1 >= 0.08 : var3 < Math.min(3.5, (double)var5) && var1 >= var6;
   }

   static float movement(double var0, double var2) {
      return (float)(var0 * (1.0 + var2));
   }

   static float runBlend(float var0) {
      return Compat1201.clamp(var0 - 1.0F, 0.0F, 1.0F);
   }

   static enum Style {
      WALK,
      BACKPEDAL,
      RUN;
   }
}
