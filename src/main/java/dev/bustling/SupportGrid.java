package dev.bustling;

import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.fml.ModList;

final class SupportGrid {
   private SupportGrid() {
   }

   static void measure(UiScrollArea var0, UiRect var1, int var2) {
      var0.setStep(35);
      var0.configure(var1, (ModSupportTab.COMPAT_MODS.size() + 1) / 2 * 35 - 4);
   }

   static UiRect at(UiScrollArea var0, int var1) {
      UiRect var2 = var0.contentRect();
      UiRect var3 = var2.columns(2, 6)[var1 & 1];
      return UiRect.of(var3.x(), var2.y() + var1 / 2 * 35 - var0.scroll(), var3.w(), 31);
   }

   static ModSupportTab.ModEntry draw(GuiGraphics var0, int var1, int var2, int var3, UiScrollArea var4, UiRect var5) {
      List var6 = ModSupportTab.COMPAT_MODS;
      ModSupportTab.ModEntry var7 = null;
      String var8 = Texts.tr("world.support_summary", ModSupportTab.loadedCount(), var6.size());
      String var9 = Texts.tr("world.support_hover_hint");
      PanelSkin.text(var0, UiKit.ellipsis(PanelSkin.font(), var8, var5.w()), var5.x(), var5.y() + 2, UiTheme.text);
      if (var5.w() >= PanelSkin.font().width(var8) + PanelSkin.font().width(var9) + 8) {
         PanelSkin.textRight(var0, var9, var5.right(), var5.y() + 2, UiTheme.muted);
      }

      UiRect var10 = var4.contentRect();
      if (var10.isEmpty()) {
         return null;
      } else {
         try (UiScissor.Scope var11 = UiScissor.push(var0, var10)) {
            for (int var12 = 0; var12 < var6.size(); var12++) {
               ModSupportTab.ModEntry var13 = (ModSupportTab.ModEntry)var6.get(var12);
               UiRect var14 = at(var4, var12);
               if (var14.y() < var10.bottom() && var14.bottom() > var10.y()) {
                  boolean var15 = ModList.get().isLoaded(var13.modId());
                  boolean var16 = var15 && !WorldSystem.isCompatDisabled(var13.modId());
                  boolean var17 = var4.viewport().contains(var1, var2) && var14.contains(var1, var2);
                  if (var17) {
                     var7 = var13;
                  }

                  String var18 = Texts.tr("world.support." + var13.key() + ".name");
                  String var19 = Texts.tr(var16 ? "world.support_active" : (var15 ? "world.support_disabled" : "world.support_missing"));
                  int var20 = var16 ? UiTheme.walk : (var15 ? UiTheme.delete : UiTheme.dim);
                  int var21 = var14.x();
                  int var22 = var14.y();
                  int var23 = var14.w();
                  PanelSkin.sectionCard(var0, var14, -1);
                  if (var17) {
                     PanelSkin.edge(var0, var21, var22, var23, var14.h(), PanelSkin.day ? 1532285 : 15710833);
                  }

                  String var25 = var13.key();

                  int var24 = switch (var25) {
                     case "create" -> 60;
                     case "xaeroworldmap" -> 54;
                     case "sable" -> 43;
                     case "realisticcruelty" -> 44;
                     case "voxy" -> 39;
                     default -> var13.icon();
                  };
                  PanelSkin.glyph(var0, var24, var21 + 5, var22 + 4, 12, var16 ? 0 : 1);
                  int var32 = var23 - 25;
                  String var33 = UiKit.ellipsis(PanelSkin.font(), var18, var32);
                  PanelSkin.lettering(var0, var33, var21 + 20, var22 + 6, UiTheme.text, var16);
                  int var27 = PanelSkin.font().width(var19);
                  String var28 = Texts.tr("world.support." + var13.key() + ".summary");
                  String var29 = UiKit.ellipsis(PanelSkin.font(), var28, var23 - 9 - var27 - (var15 ? 12 : 6));
                  if (!var29.equals("…") && PanelSkin.font().width(var29) >= 16) {
                     PanelSkin.text(var0, var29, var21 + 5, var22 + 18, UiTheme.muted);
                  }

                  if (var15) {
                     PanelSkin.led(var0, var21 + var23 - var27 - 14, var22 + 19, var16, var20);
                  }

                  PanelSkin.textRight(var0, var19, var21 + var23 - 5, var22 + 18, var20);
               }
            }
         }

         var4.drawChrome(var0, var3);
         return var7;
      }
   }
}
