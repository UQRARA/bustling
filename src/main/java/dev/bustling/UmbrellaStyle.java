package dev.bustling;

import java.util.EnumSet;
import java.util.Locale;
import java.util.stream.Collectors;

final class UmbrellaStyle {
   static final int DEFAULT_PERCENT = 60;
   static final EnumSet<UmbrellaStyle.Color> colors = EnumSet.allOf(UmbrellaStyle.Color.class);
   static int percent = 60;

   static void load(int var0, String var1) {
      percent = Compat1201.clamp((long)var0, 0, 100);
      colors.clear();
      if (var1 == null) {
         colors.addAll(EnumSet.allOf(UmbrellaStyle.Color.class));
      } else {
         String[] var5;
         for (String var2 : var5 = var1.split(",")) {
            UmbrellaStyle.Color[] var9;
            for (UmbrellaStyle.Color var6 : var9 = UmbrellaStyle.Color.values()) {
               if (var6.key().equals(var2.trim())) {
                  colors.add(var6);
               }
            }
         }
      }
   }

   static String palette() {
      return colors.stream().map(UmbrellaStyle.Color::key).collect(Collectors.joining(","));
   }

   static long seed(String var0, int var1) {
      long var2 = (long)var0.hashCode() << 32 ^ Integer.toUnsignedLong(var1);
      var2 = (var2 ^ var2 >>> 30) * -4658895280553007687L;
      var2 = (var2 ^ var2 >>> 27) * -7723592293110705685L;
      return var2 ^ var2 >>> 31;
   }

   static boolean selected(long var0) {
      return (var0 >>> 1) % 100L < percent && !colors.isEmpty();
   }

   static int delay(long var0) {
      return 4 + (int)((var0 >>> 32) % 49L);
   }

   static UmbrellaStyle.Color color(long var0) {
      int var2 = (int)((var0 >>> 16) % colors.size());

      for (UmbrellaStyle.Color var3 : colors) {
         if (var2-- == 0) {
            return var3;
         }
      }

      throw new IllegalStateException("Empty umbrella palette");
   }

   private static float ease(float var0) {
      float var1 = Compat1201.clamp(var0, 0.0F, 1.0F);
      return var1 * var1 * (3.0F - 2.0F * var1);
   }

   static float arm(float var0) {
      return ease(var0 / 0.58F);
   }

   static float canopy(float var0) {
      return ease((var0 - 0.36F) / 0.64F);
   }

   static enum Color {
      SAGE(7903105),
      NAVY(5401476),
      OCHRE(12622688),
      CLAY(11956577),
      PLUM(9467019),
      CREAM(13945780);

      final int rgb;

      private Color(int var3) {
         this.rgb = var3;
      }

      String key() {
         return this.name().toLowerCase(Locale.ROOT);
      }
   }

   static final class Motion {
      private boolean raised;
      private double start;
      private float from;

      void target(boolean var1, double var2, int var4) {
         if (this.raised != var1) {
            this.from = this.linear(var2);
            this.raised = var1;
            this.start = var2 + (this.raised ? var4 : 0);
         }
      }

      private float linear(double var1) {
         float var3 = (float)(Math.max(0.0, var1 - this.start) / 16.0);
         return Compat1201.clamp(this.from + (this.raised ? var3 : -var3), 0.0F, 1.0F);
      }

      float blend(double var1) {
         float var3 = this.linear(var1);
         return var3 * var3 * (3.0F - 2.0F * var3);
      }
   }
}
