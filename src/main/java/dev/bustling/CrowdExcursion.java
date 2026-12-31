package dev.bustling;

final class CrowdExcursion {
   boolean active;
   boolean returning;
   double x;
   double z;
   long unseenSince = -1L;
   int observed = -1;
   int returnStuckTicks;

   boolean start(double var1, double var3) {
      if (this.active && !this.returning) {
         return false;
      } else {
         if (!this.active) {
            this.x = var1;
            this.z = var3;
         }

         this.active = true;
         this.returning = false;
         this.returnStuckTicks = 0;
         return true;
      }
   }

   boolean back(CrowdData.Emitter var1, double var2, double var4, double var6) {
      return PathBranches.inside(var1, var2, var4, var6)
         || Math.hypot(var2 - this.x, var4 - this.z) < 0.55 && PathBranches.insideTravelArea(var1, var2, var4, var6);
   }

   boolean lost(int var1, long var2, boolean var4) {
      if (var1 != this.observed || var4) {
         this.unseenSince = -1L;
      }

      this.observed = var1;
      if (!var4 && this.unseenSince < 0L) {
         this.unseenSince = var2;
      }

      return this.unseenSince >= 0L && var2 - this.unseenSince >= 60L;
   }

   void clear() {
      this.active = this.returning = false;
      this.unseenSince = -1L;
      this.observed = -1;
      this.returnStuckTicks = 0;
   }
}
