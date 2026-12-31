package dev.bustling;

import net.minecraft.client.gui.GuiGraphics;

final class UiRing {
   private UiRing() {
   }

   static void draw(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5, double var6) {
      if (!(var6 <= 0.0)) {
         int var8 = var3 * var3;
         int var9 = (var3 - var4) * (var3 - var4);

         for (int var10 = -var3; var10 <= var3; var10++) {
            int var11 = var3 + 1;

            for (int var12 = -var3; var12 <= var3 + 1; var12++) {
               int var13 = var12 * var12 + var10 * var10;
               boolean var14 = var13 <= var8 && var13 > var9 && (var6 >= 1.0 || angle(var12, var10) <= var6);
               if (var14) {
                  if (var11 > var3) {
                     var11 = var12;
                  }
               } else if (var11 <= var3) {
                  var0.fill(var1 + var11, var2 + var10, var1 + var12, var2 + var10 + 1, var5);
                  var11 = var3 + 1;
               }
            }
         }
      }
   }

   private static double angle(int var0, int var1) {
      double var2 = Math.atan2(var0, -var1) / (Math.PI * 2);
      return var2 < 0.0 ? var2 + 1.0 : var2;
   }
}
