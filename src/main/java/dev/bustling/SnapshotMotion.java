package dev.bustling;

final class SnapshotMotion {
   static final double GRACE = 0.15;
   private double mean;
   double vx;
   double vz;

   void reset() {
      this.mean = this.vx = this.vz = 0.0;
   }

   double update(double var1, double var3, double var5, double var7, double var9, double var11) {
      double var13 = Math.hypot(var3, var5);
      if (var7 <= 0.0) {
         this.reset();
         return 0.05;
      } else {
         double var15 = var1;
         if (var9 <= 0.0 || var1 <= 0.0 || var1 > 0.65) {
            this.mean = 0.0;
            var15 = var13 / var7;
         }

         var15 = Compat1201.clamp(var15, 0.05, 0.6);
         this.mean = this.mean == 0.0 ? var15 : this.mean + 0.25 * (var15 - this.mean);
         double var17 = var11 / var7;
         double var19 = Compat1201.clamp(var17 + 0.2 * (this.mean - var17), this.mean * 0.55, this.mean * 1.8);
         double var21 = var13 < 1.0E-6 ? 0.0 : Math.min(var7, var11 / var19) / var13;
         this.vx = var3 * var21;
         this.vz = var5 * var21;
         return var19;
      }
   }

   static double predictionTime(double var0) {
      double var2 = Compat1201.clamp(var0, 0.0, 0.15);
      return var2 * (1.0 - 0.5 * var2 / 0.15);
   }
}
