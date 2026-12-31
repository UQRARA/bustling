package dev.bustling;

final class CrowdSpeed {
   static final double MIN = 0.1;
   static final double MAX = 6.0;

   private CrowdSpeed() {
   }

   static double lower(CrowdData.Emitter var0) {
      return bound(var0.speedMin == null ? var0.speed : var0.speedMin);
   }

   static double upper(CrowdData.Emitter var0) {
      return bound(var0.speedMax == null ? var0.speed : var0.speedMax);
   }

   static double bound(double var0) {
      return DiffuserData.clamp(var0, 0.1, 6.0, 1.0);
   }

   static void setLower(CrowdData.Emitter var0, double var1) {
      var1 = bound(var1);
      set(var0, var1, Math.max(var1, upper(var0)));
   }

   static void setUpper(CrowdData.Emitter var0, double var1) {
      var1 = bound(var1);
      set(var0, Math.min(var1, lower(var0)), var1);
   }

   static void set(CrowdData.Emitter var0, double var1, double var3) {
      var0.speedMin = var1;
      var0.speedMax = var3;
      var0.speed = (var1 + var3) * 0.5;
   }

   static void reset(CrowdData.Emitter var0) {
      var0.speed = 1.0;
      var0.speedMin = var0.speedMax = null;
   }

   static boolean valid(CrowdData.Emitter var0) {
      return var0.speedMin == null && var0.speedMax == null
         ? true
         : var0.speedMin != null && var0.speedMax != null && var0.speedMin >= 0.1 && var0.speedMax <= 6.0 && var0.speedMin <= var0.speedMax;
   }

   static boolean ranged(CrowdData.Emitter var0) {
      return var0.speedMin != null && var0.speedMax != null;
   }

   static double pace(CrowdData.Emitter var0, int var1) {
      if (!ranged(var0)) {
         return var0.speed;
      } else {
         long var2 = var0.id.hashCode() + -7046029254386353131L * (var1 + 1L);
         var2 = (var2 ^ var2 >>> 30) * -4658895280553007687L;
         var2 = (var2 ^ var2 >>> 27) * -7723592293110705685L;
         double var4 = ((var2 ^ var2 >>> 31) >>> 11) * 1.110223E-16F;
         return var0.speedMin + (var0.speedMax - var0.speedMin) * var4;
      }
   }

   static void applyPace(CrowdData.Emitter var0, double[] var1, double var2) {
      if (ranged(var0)) {
         double var4 = Math.hypot(var1[0], var1[1]);
         if (!(var4 <= 0.01)) {
            var1[0] *= var2 / var4;
            var1[1] *= var2 / var4;
         }
      }
   }
}
