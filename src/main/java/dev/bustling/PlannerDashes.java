package dev.bustling;

final class PlannerDashes {
   private PlannerDashes() {
   }

   static double phase(double var0, double var2) {
      return System.nanoTime() * 1.0E-9 * var2 % var0;
   }

   static PlannerDashes.Range clip(double var0, double var2, double var4, double var6, double var8, double var10, double var12, double var14) {
      double var16 = var4 - var0;
      double var18 = var6 - var2;
      if ((var16 != 0.0 || !(var0 < var8) && !(var0 > var12)) && (var18 != 0.0 || !(var2 < var10) && !(var2 > var14))) {
         double var20 = 0.0;
         double var22 = 1.0;
         if (var16 != 0.0) {
            double var24 = (var8 - var0) / var16;
            double var26 = (var12 - var0) / var16;
            var20 = Math.max(var20, Math.min(var24, var26));
            var22 = Math.min(var22, Math.max(var24, var26));
         }

         if (var18 != 0.0) {
            double var28 = (var10 - var2) / var18;
            double var29 = (var14 - var2) / var18;
            var20 = Math.max(var20, Math.min(var28, var29));
            var22 = Math.min(var22, Math.max(var28, var29));
         }

         return var22 > var20 ? new PlannerDashes.Range(var20, var22) : null;
      } else {
         return null;
      }
   }

   static PlannerDashes.Range clipHeight(PlannerDashes.Range var0, double var1, double var3, double var5, double var7) {
      if (var0 == null) {
         return null;
      } else if (var1 != var3) {
         double var9 = (var5 - var1) / (var3 - var1);
         double var11 = (var7 - var1) / (var3 - var1);
         double var13 = Math.max(var0.start, Math.min(var9, var11));
         double var15 = Math.min(var0.end, Math.max(var9, var11));
         return var15 > var13 ? new PlannerDashes.Range(var13, var15) : null;
      } else {
         return var1 >= var5 && var1 <= var7 ? var0 : null;
      }
   }

   static void emit(PlannerDashes.Range var0, double var1, double var3, double var5, double var7, PlannerDashes.Dash var9) {
      if (var0 != null && !(var1 < 0.001)) {
         double var10 = var0.start * var1;
         double var12 = var0.end * var1;
         double var14 = Math.floor((var10 + var3) / var5) * var5 - var3;

         for (double var16 = var14; var16 < var12; var16 += var5) {
            double var18 = Math.max(var16, var10);
            double var20 = Math.min(var16 + var7, var12);
            if (var20 > var18) {
               var9.draw(var18 / var1, var20 / var1);
            }
         }
      }
   }

   @FunctionalInterface
   interface Dash {
      void draw(double var1, double var3);
   }

   record Range(double start, double end) {
   }
}
