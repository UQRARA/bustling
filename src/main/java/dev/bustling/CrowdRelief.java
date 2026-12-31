package dev.bustling;

final class CrowdRelief {
   private long start;
   private long last;
   private long until;
   private long cooldown;
   private double originX;
   private double originZ;
   private double heading;
   private int peers;
   private double freeX;
   private double freeZ;

   boolean sample(long var1, int var3, double var4, double var6) {
      if (var1 < this.until && var1 >= this.last && var1 - this.last <= 5L) {
         this.last = var1;
         return false;
      } else {
         if (var1 - this.last > 5L || var1 < this.last || var1 < this.cooldown || Math.hypot(var4 - this.originX, var6 - this.originZ) > 0.34) {
            this.start = var1;
            this.originX = var4;
            this.originZ = var6;
            this.until = 0L;
         }

         this.last = var1;
         if (var1 - this.start < 32 + (var3 & 7)) {
            return false;
         } else {
            this.start = var1;
            this.originX = var4;
            this.originZ = var6;
            this.peers = 0;
            this.freeX = this.freeZ = 0.0;
            return true;
         }
      }
   }

   void observe(double var1, double var3) {
      double var5 = Math.hypot(var1, var3);
      if (!(var5 > 1.6)) {
         this.peers++;
         if (!(var5 < 1.0E-5)) {
            this.freeX -= var1 * (1.65 - var5) / var5;
            this.freeZ -= var3 * (1.65 - var5) / var5;
         }
      }
   }

   void choose(int var1, CrowdRelief.Clear var2) {
      if (this.peers >= 3) {
         double var3 = Math.hypot(this.freeX, this.freeZ) < 0.15 ? var1 * 2.399963 : Math.atan2(this.freeX, this.freeZ);

         for (int var5 = 0; var5 < 5; var5++) {
            int var6 = (var5 + var1 & 1) == 0 ? 1 : -1;
            double var7 = var3 + var6 * ((var5 + 1) / 2) * 0.78;
            if (var2.test(this.originX + 0.8 * Math.sin(var7), this.originZ + 0.8 * Math.cos(var7))) {
               this.heading = var7;
               this.until = this.last + 15L;
               this.cooldown = this.until + 24L;
               break;
            }
         }
      }
   }

   boolean escaping(long var1) {
      return var1 < this.until && var1 >= this.last;
   }

   double heading() {
      return this.heading;
   }

   interface Clear {
      boolean test(double var1, double var3);
   }
}
