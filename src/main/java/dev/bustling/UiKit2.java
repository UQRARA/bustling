package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.RenderTooltipEvent.Color;
import net.minecraftforge.common.MinecraftForge;

public final class UiKit2 {
   private static boolean registered;
   private static boolean drawingBustlingTooltip;

   private UiKit2() {
   }

   public static void tooltip(GuiGraphics var0, String var1, int var2, int var3) {
      if (var1 != null && !var1.isEmpty()) {
         ensureColors();
         boolean var4 = drawingBustlingTooltip;
         drawingBustlingTooltip = true;

         try {
            var0.renderTooltip(Minecraft.getInstance().font, Component.literal(var1), var2, var3);
         } finally {
            drawingBustlingTooltip = var4;
         }
      }
   }

   private static void ensureColors() {
      if (!registered) {
         registered = true;

         try {
            MinecraftForge.EVENT_BUS
               .addListener(
                  (Color var0x) -> {
                     if (drawingBustlingTooltip) {
                        int var1 = (UiTheme.panel >> 16 & 0xFF) * 299 + (UiTheme.panel >> 8 & 0xFF) * 587 + (UiTheme.panel & 0xFF) * 114 >= 160000
                           ? 3423299
                           : UiTheme.panel;
                        int var2 = -268435456 | UiTheme.darken(var1, 0.16);
                        int var3 = -268435456 | UiTheme.darken(var1, 0.02);
                        var0x.setBackgroundStart(var2);
                        var0x.setBackgroundEnd(var3);
                        var0x.setBorderStart(0xFF000000 | UiTheme.bevel);
                        var0x.setBorderEnd(0xFF000000 | UiTheme.outline);
                     }
                  }
               );
         } catch (LinkageError | RuntimeException var0) {
         }
      }
   }
}
