package dev.bustling;

final class PlayerApproach {
   static final double HOLD_DISTANCE = 2.0;
   static final double RETREAT_DISTANCE = 2.2;
   static final int ATTRACTION_TICKS = 200;
   static final int FEAR_TICKS = 100;

   private PlayerApproach() {
   }

   static double displacement(double var0, double var2) {
      return Compat1201.clamp(2.0 - var0, -var2, var2);
   }

   static boolean seesDirection(double var0, double var2, double var4, boolean var6) {
      double var7 = Math.hypot(var2, var4);
      double var9 = Math.sin(var0) * var2 + Math.cos(var0) * var4;
      return var7 < 0.001 || var9 >= var7 * (var6 ? 0.27 : 0.5);
   }

   static int dwellTicks(int var0) {
      return var0 < 0 ? 200 : 100;
   }

   static boolean perceptive(int var0) {
      return Math.floorMod(var0 * 73 + 13, 5) == 0;
   }

   static int noticeDelay(int var0, int var1) {
      return dwellTicks(var1) + Math.floorMod(var0 * 19, 25);
   }

   static boolean allowsStep(double var0, double var2, double var4, double var6) {
      double var8 = var4 * var4 + var6 * var6;
      if (var8 == 0.0) {
         return true;
      } else {
         double var10 = Compat1201.clamp(-(var0 * var4 + var2 * var6) / var8, 0.0, 1.0);
         double var12 = var0 + var10 * var4;
         double var14 = var2 + var10 * var6;
         double var16 = Math.min(4.0, var0 * var0 + var2 * var2);
         return var12 * var12 + var14 * var14 >= var16 - 1.0E-8;
      }
   }
}
