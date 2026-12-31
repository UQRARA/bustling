package dev.bustling;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

public final class UiKit {
   public static final ResourceLocation TEX_PANEL = Compat1201.rl("bustling", "textures/gui/panel.png");
   public static final ResourceLocation TEX_ICONS = Compat1201.rl("bustling", "textures/gui/icons.png");
   public static final int FONT_H = 8;
   private static final int PANEL_BANDS = 10;
   public static final int BTN_H = 18;
   private static final int SAFE_INSET = 3;
   private static final int ICON_SIZE = 12;
   private static final int ICON_GAP = 3;
   private static final int ICON_ADVANCE = 15;
   private static final String[] LOCK_ROWS = new String[]{".####.", ".#..#.", ".#..#.", "######", "##..##", "######"};

   private UiKit() {
   }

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
      PanelSkin.panel(var0, var1, var2, var3, var4);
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

   public static void banner(GuiGraphics var0, int var1, int var2, int var3, int var4) {
      PanelSkin.banner(var0, var1, var2, var3, var4);
   }

   public static void tab(GuiGraphics var0, int var1, int var2, int var3, int var4, boolean var5, boolean var6, int var7, int var8, String var9) {
      tab(var0, var1, var2, var3, var4, var5, var6, var7, var8, var9, false);
   }

   static void tab(GuiGraphics var0, int var1, int var2, int var3, int var4, boolean var5, boolean var6, int var7, int var8, String var9, boolean var10) {
      PanelSkin.tab(var0, var1, var2, var3, var4, var5, var6, var7, var8, var9, var10);
   }

   public static void lock(GuiGraphics var0, int var1, int var2, int var3) {
      PanelSkin.lock(var0, var1, var2, var3);
   }

   public static void button(GuiGraphics var0, int var1, int var2, int var3, int var4, UiKit.BtnState var5, int var6, int var7, String var8, boolean var9) {
      button(var0, var1, var2, var3, var4, var5, var6, var7, var8, var9, 0);
   }

   static void button(GuiGraphics var0, int var1, int var2, int var3, int var4, UiKit.BtnState var5, int var6, int var7, String var8, boolean var9, int var10) {
      PanelSkin.button(var0, var1, var2, var3, var4, var5, var6, var7, var8, var9, var10);
   }

   private static void drawCenteredIconAndText(
      GuiGraphics var0,
      int var1,
      int var2,
      int var3,
      int var4,
      int var5,
      int var6,
      int var7,
      int var8,
      int var9,
      String var10,
      int var11,
      int var12,
      boolean var13
   ) {
      if (var3 > 2 && var4 > 2) {
         Font var14 = Minecraft.getInstance().font;
         String var15 = var10 == null ? "" : var10;
         boolean var16 = var9 >= 0;
         int var17 = Math.max(0, var6 - (var16 ? 15 : 0));
         String var18 = var15.isEmpty() ? "" : ellipsis(var14, var15, var17);
         int var19 = var18.isEmpty() ? 0 : var14.width(var18);
         int var20 = var4 <= 12 ? var2 : var2 + 1;
         int var21 = var4 <= 12 ? var2 + var4 : var2 + var4 - 1;
         var0.enableScissor(var1 + 1, var20, var1 + var3 - 1, var21);

         try {
            if (var16 && var19 > 0) {
               int var28 = 15 + var19;
               int var23 = var5 + Math.max(0, (var6 - var28) / 2);
               if (var13) {
                  lock(var0, var23 + 3, var7 + 3, var11);
               } else {
                  icon(var0, var9, var23, var7, var11);
               }

               var0.drawString(var14, var18, var23 + 15, var8, var12, !lightPanel());
            } else if (var16) {
               int var22 = var5 + Math.max(0, (var6 - 12) / 2);
               if (var13) {
                  lock(var0, var22 + 3, var7 + 3, var11);
               } else {
                  icon(var0, var9, var22, var7, var11);
               }
            } else if (var19 > 0) {
               int var27 = var5 + Math.max(0, (var6 - var19) / 2);
               var0.drawString(var14, var18, var27, var8, var12, !lightPanel());
            }
         } finally {
            var0.disableScissor();
         }
      }
   }

   public static void field(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5) {
      PanelSkin.field(var0, var1, var2, var3, var4, var5);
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
      PanelSkin.rule(var0, var1, var2, var3);
   }

   public static void sectionCard(GuiGraphics var0, UiRect var1, int var2) {
      PanelSkin.sectionCard(var0, var1, var2);
   }

   public static void labeledRow(GuiGraphics var0, Font var1, UiRect var2, int var3, int var4, int var5, String var6, int var7, int var8) {
      PanelSkin.labeledRow(var0, var1, var2, var3, var4, var5, var6, var7, var8);
   }

   public static int badge(GuiGraphics var0, Font var1, int var2, int var3, String var4, int var5) {
      return PanelSkin.badge(var0, var1, var2, var3, var4, var5);
   }

   public static void led(GuiGraphics var0, int var1, int var2, boolean var3, int var4) {
      PanelSkin.led(var0, var1, var2, var3, var4);
   }

   public static void chevron(GuiGraphics var0, int var1, int var2, int var3, int var4) {
      PanelSkin.chevron(var0, var1, var2, var3, var4);
   }

   private static void drawFittedIcon(GuiGraphics var0, int var1, int var2, int var3, int var4, int var5, int var6) {
      int var7 = Math.max(4, Math.min(var4 - 4, var5 - 4));
      if (var7 >= 12) {
         icon(var0, var1, var2 + (var4 - 12) / 2, var3 + (var5 - 12) / 2, var6);
      } else {
         float var8 = var7 / 12.0F;
         float var9 = 12.0F * var8;
         var0.pose().pushPose();
         var0.pose().translate(var2 + (var4 - var9) * 0.5F, var3 + (var5 - var9) * 0.5F, 0.0F);
         var0.pose().scale(var8, var8, 1.0F);
         icon(var0, var1, 0, 0, var6);
         var0.pose().popPose();
      }
   }

   public static void icon(GuiGraphics var0, int var1, int var2, int var3, int var4) {
      PanelSkin.icon(var0, var1, var2, var3, var4);
   }

   public static int text(GuiGraphics var0, String var1, int var2, int var3, int var4) {
      return PanelSkin.text(var0, var1, var2, var3, var4);
   }

   public static int textCenter(GuiGraphics var0, String var1, int var2, int var3, int var4) {
      return PanelSkin.textCenter(var0, var1, var2, var3, var4);
   }

   public static int textRight(GuiGraphics var0, String var1, int var2, int var3, int var4) {
      return PanelSkin.textRight(var0, var1, var2, var3, var4);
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

   public static enum BtnState {
      NORMAL,
      HOVER,
      ACTIVE,
      DISABLED;
   }
}
