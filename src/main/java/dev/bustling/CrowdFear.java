package dev.bustling;

final class CrowdFear {
   private static final double RADIUS = 12.0;
   private long lastExposure = Long.MIN_VALUE;
   private long started;
   private int duration;
   private double x;
   private double z;
   int direction;
   double intensity;

   boolean react(CrowdFear.Field var1, long var2, int var4, double var5, boolean var7) {
      this.intensity = 0.0;
      if (var1.strength <= 0.0) {
         return false;
      } else {
         boolean var8 = this.lastExposure == Long.MIN_VALUE || var2 < this.lastExposure || var2 - this.lastExposure > 40L;
         this.lastExposure = var2;
         if (var8) {
            this.started = var2;
            this.duration = 14 + (int)(50.0 * var1.strength) + Math.floorMod(var4 * 7, 9);
            this.direction = 0;
            this.x = var1.dx;
            this.z = var1.dz;
            double var9 = Math.hypot(this.x, this.z);
            if (var9 < 0.24 * var1.total) {
               if (!var7 && !(Math.hypot(var1.nearestX, var1.nearestZ) < 0.01)) {
                  double var11 = (var4 & 1) == 0 ? 1 : -1;
                  this.x = var11 * var1.nearestZ;
                  this.z = -var11 * var1.nearestX;
               } else {
                  this.x = Math.sin(var5);
                  this.z = Math.cos(var5);
               }

               var9 = Math.hypot(this.x, this.z);
            }

            this.x /= var9;
            this.z /= var9;
         }

         long var13 = this.duration - (var2 - this.started);
         if (var13 <= 0L) {
            return false;
         } else {
            this.intensity = var1.strength * Math.min(1.0, var13 / 12.0);
            return true;
         }
      }
   }

   double dx() {
      return this.x;
   }

   double dz() {
      return this.z;
   }

   static final class Field {
      double dx;
      double dz;
      double nearestX;
      double nearestY;
      double nearestZ;
      double strength;
      double total;

      void reset() {
         this.dx = this.dz = this.strength = this.total = 0.0;
      }

      void add(double var1, double var3, double var5) {
         double var7 = var1 * var1 + var5 * var5;
         if (!(Math.abs(var3) >= 4.0) && !(var7 >= 144.0)) {
            double var9 = Math.sqrt(var7);
            double var11 = 1.0 - var9 / 12.0;
            if (var11 > this.strength) {
               this.nearestX = var1;
               this.nearestY = var3;
               this.nearestZ = var5;
               this.strength = var11;
            }

            this.total += var11;
            double var13 = var11 / Math.max(var9, 0.35);
            this.dx += var1 * var13;
            this.dz += var5 * var13;
         }
      }
   }
}
