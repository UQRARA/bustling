package dev.bustling;

import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.event.RenderGuiEvent.Post;

final class DwellHud {
   private static final int SIZE = 7;
   private static final int SAMPLE_GRID = 4;
   private static final int SAMPLES = 16;
   private static final double[][] CIRCLE = circle();

   private DwellHud() {
   }

   static void render(Post var0) {
      Minecraft var1 = Minecraft.getInstance();
      if (var1.screen == null && !var1.options.hideGui) {
         GuiGraphics var2 = var0.getGuiGraphics();
         JurisdictionClient.renderBanner(var2);
         JurisdictionClient.renderInfoBox(var2);
         double var3 = CrowdNavigation.dwellProgress(var1);
         if (!(var3 < 0.0)) {
            int var5 = (var2.guiWidth() - 7) / 2;
            byte var6 = 8;
            int var7 = WorldSystem.playerRadius < 0 ? 16317180 : 16735586;

            for (int var8 = 0; var8 < CIRCLE.length; var8++) {
               double[] var9 = CIRCLE[var8];
               if (var9.length != 0) {
                  int var10 = var5 + var8 % 7;
                  int var11 = var6 + var8 / 7;
                  int var12 = 0;

                  for (double var16 : var9) {
                     if (var16 < var3) {
                        var12++;
                     }
                  }

                  if (var12 < var9.length) {
                     int var18 = 96 * var9.length / 16 << 24 | 3488838;
                     var2.fill(var10, var11, var10 + 1, var11 + 1, var18);
                  }

                  if (var12 != 0) {
                     var2.fill(var10, var11, var10 + 1, var11 + 1, 255 * var12 / 16 << 24 | var7);
                  }
               }
            }
         }
      }
   }

   private static double[][] circle() {
      double[][] var0 = new double[49][];
      double var1 = 3.5;

      for (int var3 = 0; var3 < var0.length; var3++) {
         double[] var4 = new double[16];
         int var5 = 0;

         for (int var6 = 0; var6 < 16; var6++) {
            double var7 = var3 % 7 - var1 + (var6 % 4 + 0.5) / 4.0;
            double var9 = var3 / 7 - var1 + (var6 / 4 + 0.5) / 4.0;
            if (!(var7 * var7 + var9 * var9 > var1 * var1)) {
               double var11 = Math.atan2(var7, -var9) / (Math.PI * 2);
               var4[var5++] = var11 < 0.0 ? var11 + 1.0 : var11;
            }
         }

         var0[var3] = Arrays.copyOf(var4, var5);
      }

      return var0;
   }
}
