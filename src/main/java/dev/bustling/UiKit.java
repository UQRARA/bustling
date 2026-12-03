package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

public final class UiKit {
   public static final ResourceLocation TEX_PANEL = new ResourceLocation("bustling", "textures/gui/panel.png");
   public static final ResourceLocation TEX_ICONS = new ResourceLocation("bustling", "textures/gui/icons.png");
   public static final int FONT_H = 8;
   private static final int PANEL_BANDS = 10;
   public static final int BTN_H = 18;
   private static final String[] LOCK_ROWS = new String[]{".####.", ".#..#.", ".#..#.", "######", "##..##", "######"};

   public static void pushColor(GuiGraphics var0, int var1) {
      var0.setColor((var1 >> 16 & 0xFF) / 255.0F, (var1 >> 8 & 0xFF) / 255.0F, (var1 & 0xFF) / 255.0F, 1.0F);
   }

   public static void popColor(GuiGraphics var0) {
      var0.setColor(1.0F, 1.0F, 1.0F, 1.0F);
   }

   public static void fill(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5) {
      if (var3 > 0 && var4 > 0) {
         var0.fill(var1, var2, var1 + var3, var2 + var4, var5);
      }
   }

   public static void fillA(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5, int var6) {
      fill(var0, var1, var2, var3, var4, UiTheme.alpha(var5, var6));
   }

   public static void blit(GuiGraphics var0, ResourceLocation var1, int var2, int var3, int var4, int var5, int var6, int var7) {
      if (var6 > 0 && var7 > 0) {
         var0.blit(var1, var2, var3, var4, var5, var6, var7);
      }
   }

   public static void blit(GuiGraphics var0, ResourceLocation var1, int var2, int var3, int var4, int var5, int var6, int var7, int var8) {
      if (var8 >= 0) {
         pushColor(var0, var8);
      }

      blit(var0, var1, var2, var3, var4, var5, var6, var7);
      if (var8 >= 0) {
         popColor(var0);
      }
   }

   public static void nine(GuiGraphics var0, ResourceLocation var1, int var2, int var3, int var4, int var5, int var6, int var7, int var8, int var9, int var10) {
      if (var8 > 0 && var9 > 0) {
         int var11 = Math.min(var5, Math.min(var8 / 2, var9 / 2));
         if (var11 != var5) {
            blit(var0, var1, var6, var7, var2, var3, var8, var9, var10);
         } else {
            int var12 = var4 - 2 * var5;
            int var13 = var4 - 2 * var5;
            if (var10 >= 0) {
               pushColor(var0, var10);
            }

            blit(var0, var1, var6, var7, var2, var3, var11, var11);
            blit(var0, var1, var6 + var8 - var11, var7, var2 + var4 - var11, var3, var11, var11);
            blit(var0, var1, var6, var7 + var9 - var11, var2, var3 + var4 - var11, var11, var11);
            blit(var0, var1, var6 + var8 - var11, var7 + var9 - var11, var2 + var4 - var11, var3 + var4 - var11, var11, var11);

            for (int var14 = var11; var14 < var8 - var11; var14 += var12) {
               int var15 = Math.min(var12, var8 - var11 - var14);
               blit(var0, var1, var6 + var14, var7, var2 + var11, var3, var15, var11);
               blit(var0, var1, var6 + var14, var7 + var9 - var11, var2 + var11, var3 + var4 - var11, var15, var11);
            }

            for (int var18 = var11; var18 < var9 - var11; var18 += var13) {
               int var20 = Math.min(var13, var9 - var11 - var18);
               blit(var0, var1, var6, var7 + var18, var2, var3 + var11, var11, var20);
               blit(var0, var1, var6 + var8 - var11, var7 + var18, var2 + var4 - var11, var3 + var11, var11, var20);
            }

            if (var8 - 2 * var11 > 0 && var9 - 2 * var11 > 0) {
               for (int var19 = var11; var19 < var8 - var11; var19 += var12) {
                  int var21 = Math.min(var12, var8 - var11 - var19);

                  for (int var16 = var11; var16 < var9 - var11; var16 += var13) {
                     int var17 = Math.min(var13, var9 - var11 - var16);
                     blit(var0, var1, var6 + var19, var7 + var16, var2 + var11, var3 + var11, var21, var17);
                  }
               }
            }

            if (var10 >= 0) {
               popColor(var0);
            }
         }
      }
   }

   public static void panel(GuiGraphics var0, int var1, int var2, int var3, int var4) {
      for (int var5 = 0; var5 < 10; var5++) {
         double var6 = var5 / 9.0;
         int var8 = var6 < 0.5 ? UiTheme.lighten(UiTheme.panel, 0.05 * (1.0 - var6)) : UiTheme.darken(UiTheme.panel, 0.05 * var6);
         int var9 = var2 + (int)((long)var4 * var5 / 10L);
         int var10 = var2 + (int)((long)var4 * (var5 + 1) / 10L);
         fill(var0, var1, var9, var3, var10 - var9, 0xFF000000 | var8);
      }

      border(var0, var1, var2, var3, var4, UiTheme.outline, 2);
      fillA(var0, var1 + 2, var2 + 1, var3 - 4, 1, UiTheme.bevel, 120);
      fillA(var0, var1 + 1, var2 + 2, 1, var4 - 4, UiTheme.bevel, 90);
      fillA(var0, var1 + 2, var2 + var4 - 2, var3 - 4, 1, UiTheme.shade, 200);
      fillA(var0, var1 + var3 - 2, var2 + 2, 1, var4 - 4, UiTheme.shade, 160);
      fillA(var0, var1 + 2, var2 + 2, 3, 1, UiTheme.copper, 150);
      fillA(var0, var1 + 2, var2 + 2, 1, 3, UiTheme.copper, 150);
      fillA(var0, var1 + var3 - 5, var2 + 2, 3, 1, UiTheme.copper, 110);
      fillA(var0, var1 + var3 - 3, var2 + 2, 1, 3, UiTheme.copper, 110);
   }

   public static void border(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5, int var6) {
      int var7 = 0xFF000000 | var5;
      fill(var0, var1 + var6, var2, var3 - 2 * var6, 1, var7);
      fill(var0, var1 + var6, var2 + var4 - 1, var3 - 2 * var6, 1, var7);
      fill(var0, var1, var2 + var6, 1, var4 - 2 * var6, var7);
      fill(var0, var1 + var3 - 1, var2 + var6, 1, var4 - 2 * var6, var7);

      for (int var8 = 0; var8 < var6; var8++) {
         fill(var0, var1 + var6 - 1 - var8, var2 + var8, 1, 1, var7);
         fill(var0, var1 + var3 - var6 + var8, var2 + var8, 1, 1, var7);
         fill(var0, var1 + var6 - 1 - var8, var2 + var4 - 1 - var8, 1, 1, var7);
         fill(var0, var1 + var3 - var6 + var8, var2 + var4 - 1 - var8, 1, 1, var7);
      }
   }

   public static void banner(GuiGraphics graphics, int x, int y, int width, int accent) {
      int color = lightPanel()
            ? UiTheme.mix(accent, UiTheme.panel, 0.86)
            : UiTheme.mix(UiTheme.darken(accent, 0.34), UiTheme.panel, 0.28);
      int tileWidth = 8;
      int height = 18;
      int rightEdge = width - tileWidth;
      pushColor(graphics, color);
      blit(graphics, TEX_PANEL, x, y, 0, 0, tileWidth, height);

      for (int offset = tileWidth; offset < rightEdge; offset += tileWidth) {
         int drawWidth = Math.min(tileWidth, rightEdge - offset);
         blit(graphics, TEX_PANEL, x + offset, y, tileWidth, 0, drawWidth, height);
      }

      blit(graphics, TEX_PANEL, x + rightEdge, y, 2 * tileWidth, 0, tileWidth, height);
      popColor(graphics);
      fillA(graphics, x + 2, y + height, width - 4, 1, UiTheme.copper, 120);
   }

   public static void tab(GuiGraphics var0, int var1, int var2, int var3, int var4, boolean var5, boolean var6, int var7, int var8, String var9) {
      if (var5) {
         fill(var0, var1, var2, var3, var4, 0xFF000000 | UiTheme.card);
         fillA(var0, var1, var2, var3, 1, UiTheme.bevel, 210);
         fillA(var0, var1, var2, 1, var4, UiTheme.bevel, 110);
         fillA(var0, var1 + var3 - 1, var2, 1, var4, UiTheme.shade, 170);
         fillA(var0, var1, var2 + var4 - 2, var3, 2, var7, 190);
      } else if (var6) {
         fillA(var0, var1, var2, var3, var4, UiTheme.card, 90);
         fillA(var0, var1, var2, var3, 1, UiTheme.bevel, 70);
      }

      int var10 = var5 ? UiTheme.text : (var6 ? UiTheme.text : UiTheme.muted);
      int var11 = !var5 && !var6 ? UiTheme.dim : var7;
      Font var12 = Minecraft.getInstance().font;
      int var13 = var9 == null ? 0 : var12.width(var9);
      int var14 = (var8 >= 0 ? 16 : 0) + var13;
      int var15 = var1 + (var3 - var14) / 2;
      if (var8 >= 0) {
         icon(var0, var8, var15, var2 + (var4 - 12) / 2, var11);
      }

      if (var13 > 0) {
         var0.drawString(var12, var9, var15 + (var8 >= 0 ? 16 : 0), var2 + (var4 - 8) / 2, var10, !lightPanel());
      }
   }

   public static void lock(GuiGraphics var0, int var1, int var2, int var3) {
      for (int var4 = 0; var4 < LOCK_ROWS.length; var4++) {
         for (int var5 = 0; var5 < 6; var5++) {
            if (LOCK_ROWS[var4].charAt(var5) == '#') {
               fillA(var0, var1 + var5, var2 + var4, 1, 1, var3, 255);
            }
         }
      }
   }

   public static void button(GuiGraphics var0, int var1, int var2, int var3, int var4, UiKit.BtnState var5, int var6, int var7, String var8, boolean var9) {
      int var10 = switch (var5) {
         case HOVER -> UiTheme.lighten(UiTheme.button, 0.18);
         case ACTIVE -> UiTheme.lighten(UiTheme.button, 0.06);
         case DISABLED -> lightPanel() ? UiTheme.mix(UiTheme.button, UiTheme.panel, 0.6) : UiTheme.darken(UiTheme.button, 0.25);
         default -> UiTheme.button;
      };
      nine(var0, TEX_PANEL, 32, 0, 12, 4, var1, var2, var3, var4, var10);
      if (var5 == UiKit.BtnState.HOVER) {
         fillA(var0, var1 + 3, var2 + 1, var3 - 6, 1, UiTheme.lighten(var10, 0.5), 120);
      }

      if (var5 == UiKit.BtnState.ACTIVE) {
         fillA(var0, var1 + 2, var2 + 2, var3 - 4, var4 - 4, var6, 52);
         fillA(var0, var1 + 3, var2 + var4 - 3, var3 - 6, 1, var6, 170);
      }

      int var11 = var5 == UiKit.BtnState.DISABLED ? UiTheme.dim : UiTheme.text;
      int var12 = var5 == UiKit.BtnState.DISABLED ? UiTheme.dim : (var5 == UiKit.BtnState.ACTIVE ? var6 : UiTheme.text);
      if (var9) {
         if (var5 == UiKit.BtnState.DISABLED) {
            lock(var0, var1 + (var3 - 6) / 2, var2 + (var4 - 6) / 2, var12);
         } else if (var7 >= 0) {
            icon(var0, var7, var1 + (var3 - 12) / 2, var2 + (var4 - 12) / 2, var12);
         }
      } else if (var7 < 0 || var8 != null && !var8.isEmpty()) {
         Font var13 = Minecraft.getInstance().font;
         int var14 = var8 == null ? 0 : var13.width(var8);
         if (var7 >= 0 && var14 > 0) {
            int var15 = 16 + var14;
            int var16 = var1 + Math.max(2, (var3 - var15) / 2);
            if (var5 == UiKit.BtnState.DISABLED) {
               lock(var0, var16 + 3, var2 + (var4 - 6) / 2, var12);
            } else {
               icon(var0, var7, var16, var2 + (var4 - 12) / 2, var12);
            }

            var0.drawString(var13, var8, var16 + 16, var2 + (var4 - 8) / 2, var11, !lightPanel());
         } else if (var14 > 0) {
            if (var5 == UiKit.BtnState.DISABLED) {
               lock(var0, var1 + 4, var2 + (var4 - 6) / 2, var12);
            }

            var0.drawString(var13, var8, var1 + (var3 - var14) / 2, var2 + (var4 - 8) / 2, var11, !lightPanel());
         }
      } else {
         if (var5 == UiKit.BtnState.DISABLED) {
            lock(var0, var1 + (var3 - 6) / 2, var2 + (var4 - 6) / 2, var12);
         } else {
            icon(var0, var7, var1 + (var3 - 12) / 2, var2 + (var4 - 12) / 2, var12);
         }
      }
   }

   public static void field(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5) {
      nine(var0, TEX_PANEL, 72, 0, 12, 4, var1, var2, var3, var4, var5);
      fillA(var0, var1 + 2, var2 + 1, var3 - 4, 1, 0, 46);
      fillA(var0, var1 + 1, var2 + 2, 1, var4 - 4, 0, 34);
      fillA(var0, var1 + 2, var2 + var4 - 2, var3 - 4, 1, 16777215, 18);
      fillA(var0, var1 + var3 - 2, var2 + 2, 1, var4 - 4, 16777215, 12);
   }

   public static void listBox(GuiGraphics var0, int var1, int var2, int var3, int var4) {
      field(var0, var1, var2, var3, var4, UiTheme.list);
   }

   public static void shadow(GuiGraphics var0, int var1, int var2, int var3, int var4) {
      fillA(var0, var1 + 3, var2 + 3, var3, var4, 0, 34);
      fillA(var0, var1 + 2, var2 + 2, var3, var4, 0, 52);
      fillA(var0, var1 + 1, var2 + 1, var3, var4, 0, 72);
   }

   public static void rule(GuiGraphics var0, int var1, int var2, int var3) {
      fillA(var0, var1 + 2, var2, var3 - 4, 1, UiTheme.copper, 150);
      fillA(var0, var1 + 2, var2 + 1, var3 - 4, 1, UiTheme.shade, 120);
   }

   public static void led(GuiGraphics var0, int var1, int var2, boolean var3, int var4) {
      blit(var0, TEX_PANEL, var1, var2, var3 ? 174 : 184, var3 ? 0 : 0, 6, 6, var3 ? var4 : UiTheme.dim);
   }

   public static void chevron(GuiGraphics var0, int var1, int var2, int var3, int var4) {
      short var5 = switch (var1) {
         case 0 -> 198;
         case 1 -> 208;
         case 2 -> 218;
         default -> 228;
      };
      blit(var0, TEX_PANEL, var2, var3, var5, 0, 6, 6, var4);
   }

   public static void icon(GuiGraphics var0, int var1, int var2, int var3, int var4) {
      if (var1 >= 0) {
         int[] var5 = UiIcons.uv(var1);
         blit(var0, TEX_ICONS, var2, var3, var5[0], var5[1], 12, 12, var4);
      }
   }

   public static int text(GuiGraphics var0, String var1, int var2, int var3, int var4) {
      return var0.drawString(Minecraft.getInstance().font, var1, var2, var3, var4, !lightPanel());
   }

   public static int textCenter(GuiGraphics var0, String var1, int var2, int var3, int var4) {
      Font var5 = Minecraft.getInstance().font;
      return var0.drawString(var5, var1, var2 - var5.width(var1) / 2, var3, var4, !lightPanel());
   }

   public static int textRight(GuiGraphics var0, String var1, int var2, int var3, int var4) {
      Font var5 = Minecraft.getInstance().font;
      return var0.drawString(var5, var1, var2 - var5.width(var1), var3, var4, !lightPanel());
   }

   public static String ellipsis(Font var0, String var1, int var2) {
      if (var2 <= 0) {
         return "";
      } else if (var0.width(var1) <= var2) {
         return var1;
      } else {
         int var3 = var2 - var0.width("…");
         if (var3 < 0) {
            return "";
         } else {
            int var4 = 0;
            int var5 = var1.codePointCount(0, var1.length());

            while (var4 < var5) {
               int var6 = var4 + (var5 - var4 + 1) / 2;
               int var7 = var1.offsetByCodePoints(0, var6);
               if (var0.width(var1.substring(0, var7)) <= var3) {
                  var4 = var6;
               } else {
                  var5 = var6 - 1;
               }
            }

            return var1.substring(0, var1.offsetByCodePoints(0, var4)) + "…";
         }
      }
   }

   public static void tooltip(GuiGraphics var0, String var1, int var2, int var3) {
      UiKit2.tooltip(var0, var1, var2, var3);
   }

   private static boolean lightPanel() {
      return (UiTheme.panel >> 16 & 0xFF) * 299 + (UiTheme.panel >> 8 & 0xFF) * 587 + (UiTheme.panel & 0xFF) * 114 >= 160000;
   }

   private UiKit() {
   }

   public static enum BtnState {
      NORMAL,
      HOVER,
      ACTIVE,
      DISABLED;
   }
}
