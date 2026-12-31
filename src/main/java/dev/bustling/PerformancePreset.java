package dev.bustling;

import java.util.Locale;

enum PerformancePreset {
   PERFORMANCE(10277968, 12, 96, 192, 16, 0.5, 1, false, false, 24.0, 144.0, 3.4),
   BALANCED(4434161, 24, 192, 512, 32, 0.35, 2, false, true, 108.0, 240.0, 1.8),
   QUALITY(15756392, 64, 384, 1024, 0, 0.2, 4, true, true, 420.0, 420.0, 0.9);

   final int color;
   final int radius;
   final int visibleRadius;
   final int count;
   final int budget;
   final int detailRange;
   final boolean shadows;
   final boolean footsteps;
   final double standing;
   final double closedGearSpeed;
   final double openGearSpeed;
   final double blinkInterval;

   private PerformancePreset(
      int var3, int var4, int var5, int var6, int var7, double var8, int var10, boolean var11, boolean var12, double var13, double var15, double var17
   ) {
      this.color = var3;
      this.radius = var4;
      this.visibleRadius = var5;
      this.count = var6;
      this.detailRange = var7;
      this.standing = var8;
      this.budget = var10;
      this.shadows = var11;
      this.footsteps = var12;
      this.closedGearSpeed = var13;
      this.openGearSpeed = var15;
      this.blinkInterval = var17;
   }

   String key() {
      return this.name().toLowerCase(Locale.ROOT);
   }

   static PerformancePreset read(String var0) {
      PerformancePreset[] var4;
      for (PerformancePreset var1 : var4 = values()) {
         if (var1.key().equals(var0.trim())) {
            return var1;
         }
      }

      return null;
   }
}
